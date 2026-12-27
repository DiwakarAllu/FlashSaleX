package com.flashsalex.cdc.service;

import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;

import org.apache.kafka.clients.producer.ProducerRecord;
import org.bson.BsonDocument;
import org.bson.BsonTimestamp;
import org.bson.Document;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.availability.AvailabilityChangeEvent;
import org.springframework.boot.availability.ReadinessState;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.SmartLifecycle;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

import com.flashsalex.cdc.event.ProductChangeRecord;
import com.flashsalex.cdc.event.ProductChangeRecordMapper;
import com.mongodb.client.ChangeStreamIterable;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoChangeStreamCursor;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoDatabase;
import com.mongodb.client.model.changestream.ChangeStreamDocument;
import com.mongodb.client.model.changestream.FullDocument;
import com.mongodb.client.model.changestream.OperationType;

import lombok.extern.slf4j.Slf4j;

@Component
@Slf4j
@ConditionalOnProperty(name = "cdc.enabled", havingValue = "true", matchIfMissing = true)
public class ProductChangeStreamPublisher implements SmartLifecycle {

    private static final String CHECKPOINT_ID = "product-products";
    private static final Duration PUBLISH_TIMEOUT = Duration.ofSeconds(30);
    private static final Duration RETRY_DELAY = Duration.ofSeconds(5);

    private final MongoClient mongoClient;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final ApplicationEventPublisher eventPublisher;
    private final String databaseName;
    private final String topic;
    private final AtomicReference<State> state = new AtomicReference<>(State.STOPPED);
    private volatile boolean running;
    private Thread worker;

    public ProductChangeStreamPublisher(
            MongoClient mongoClient,
            KafkaTemplate<String, String> kafkaTemplate,
            ApplicationEventPublisher eventPublisher,
            @Value("${cdc.mongodb.database:flashsalex-products}") String databaseName,
            @Value("${cdc.product.topic:flashsalex.flashsalex-products.products}") String topic
    ) {
        this.mongoClient = mongoClient;
        this.kafkaTemplate = kafkaTemplate;
        this.eventPublisher = eventPublisher;
        this.databaseName = databaseName;
        this.topic = topic;
    }

    @Override
    public synchronized void start() {
        if (running) {
            return;
        }
        running = true;
        state.set(State.STARTING);
        worker = new Thread(this::runPublisher, "product-change-stream");
        worker.setDaemon(true);
        worker.start();
    }

    @Override
    public synchronized void stop() {
        running = false;
        if (worker != null) {
            worker.interrupt();
            try {
                worker.join(TimeUnit.SECONDS.toMillis(5));
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            }
        }
        state.set(State.STOPPED);
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    @Override
    public boolean isAutoStartup() {
        return true;
    }

    @Override
    public int getPhase() {
        return Integer.MAX_VALUE;
    }

    public State getState() {
        return state.get();
    }

    private void runPublisher() {
        MongoDatabase database = mongoClient.getDatabase(databaseName);
        MongoCollection<Document> products = database.getCollection("products");
        MongoCollection<Document> checkpoints = database.getCollection("cdc_checkpoints");

        while (running) {
            try {
                watchChanges(database, products, checkpoints);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                break;
            } catch (Exception exception) {
                if (!running) {
                    break;
                }
                state.set(State.RETRYING);
                publishReadiness(ReadinessState.REFUSING_TRAFFIC);
                log.error("Product CDC stream failed; retrying from its last Kafka-acked offset",
                        exception);
                try {
                    Thread.sleep(RETRY_DELAY.toMillis());
                } catch (InterruptedException interruptedException) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
        state.set(State.STOPPED);
        publishReadiness(ReadinessState.REFUSING_TRAFFIC);
    }

    private void publishSnapshot(MongoCollection<Document> products)
            throws InterruptedException, ExecutionException, TimeoutException {
        try (var cursor = products.find().iterator()) {
            while (running && cursor.hasNext()) {
                Document product = cursor.next();
                ProductChangeRecord record = ProductChangeRecordMapper.map(
                        "r", product, new Document("_id", product.get("_id"))
                );
                publish(record);
            }
        }
    }

    private void watchChanges(
            MongoDatabase database,
            MongoCollection<Document> products,
            MongoCollection<Document> checkpoints
    ) throws InterruptedException, ExecutionException, TimeoutException {
        BsonDocument resumeToken = loadResumeToken(checkpoints);
        ChangeStreamIterable<Document> changes = products.watch()
                .fullDocument(FullDocument.UPDATE_LOOKUP)
                .maxAwaitTime(1, TimeUnit.SECONDS);
        if (resumeToken != null) {
            changes = changes.resumeAfter(resumeToken);
        } else {
            Document hello = database.runCommand(new Document("hello", 1));
            Object operationTime = hello.get("operationTime");
            if (!(operationTime instanceof BsonTimestamp timestamp)) {
                throw new IllegalStateException(
                        "MongoDB hello response did not contain an operation time"
                );
            }
            changes = changes.startAtOperationTime(timestamp);
        }

        try (MongoChangeStreamCursor<ChangeStreamDocument<Document>> cursor = changes.cursor()) {
            publishSnapshot(products);
            state.set(State.RUNNING);
            publishReadiness(ReadinessState.ACCEPTING_TRAFFIC);
            while (running) {
                ChangeStreamDocument<Document> change = cursor.tryNext();
                if (change == null) {
                    continue;
                }
                publishChange(change);
                BsonDocument token = change.getResumeToken();
                if (token != null) {
                    storeResumeToken(checkpoints, token);
                }
            }
        }
    }

    private void publishChange(ChangeStreamDocument<Document> change)
            throws InterruptedException, ExecutionException, TimeoutException {
        OperationType operationType = change.getOperationType();
        Document documentKey = change.getDocumentKey() == null
                ? null
                : Document.parse(change.getDocumentKey().toJson());
        if (documentKey == null) {
            throw new IllegalStateException("MongoDB change event did not contain a document key");
        }

        String operation = switch (operationType) {
            case INSERT -> "c";
            case UPDATE, REPLACE -> "u";
            case DELETE -> "d";
            default -> null;
        };
        if (operation == null) {
            log.debug("Ignoring MongoDB change operation {}", operationType);
            return;
        }
        ProductChangeRecord record = ProductChangeRecordMapper.map(
                operation, change.getFullDocument(), documentKey
        );
        publish(record);
    }

    private void publish(ProductChangeRecord record)
            throws InterruptedException, ExecutionException, TimeoutException {
        ProducerRecord<String, String> kafkaRecord =
                new ProducerRecord<>(topic, record.key(), record.value());
        kafkaTemplate.send(kafkaRecord).get(
                PUBLISH_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS
        );
    }

    private BsonDocument loadResumeToken(MongoCollection<Document> checkpoints) {
        Document checkpoint = checkpoints.find(new Document("_id", CHECKPOINT_ID)).first();
        if (checkpoint == null) {
            return null;
        }
        String token = checkpoint.getString("resumeToken");
        return token == null ? null : BsonDocument.parse(token);
    }

    private void storeResumeToken(
            MongoCollection<Document> checkpoints,
            BsonDocument token
    ) {
        checkpoints.replaceOne(
                new Document("_id", CHECKPOINT_ID),
                new Document("_id", CHECKPOINT_ID).append("resumeToken", token.toJson()),
                new com.mongodb.client.model.ReplaceOptions().upsert(true)
        );
    }

    private void publishReadiness(ReadinessState readinessState) {
        AvailabilityChangeEvent.publish(eventPublisher, this, readinessState);
    }

    public enum State {
        STARTING,
        RUNNING,
        RETRYING,
        STOPPED
    }
}
