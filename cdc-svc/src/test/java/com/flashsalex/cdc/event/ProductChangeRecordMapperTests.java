package com.flashsalex.cdc.event;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;

class ProductChangeRecordMapperTests {

    @Test
    void mapsProductSnapshotToSearchCompatibleRecord() {
        ObjectId id = new ObjectId("65f123456789abcdef012345");
        Document product = new Document("_id", id)
                .append("title", "Demo Coffee")
                .append("price", "18.50");

        ProductChangeRecord record = ProductChangeRecordMapper.map(
                "r", product, new Document("_id", id)
        );

        assertTrue(record.key().contains("65f123456789abcdef012345"));
        assertTrue(record.value().contains("\"op\": \"r\""));
        assertTrue(record.value().contains("\"after\""));
        assertTrue(record.value().contains("\"title\": \"Demo Coffee\""));
    }

    @Test
    void mapsDeleteWithDocumentKeyAsBeforePayload() {
        ObjectId id = new ObjectId("65f123456789abcdef012345");

        ProductChangeRecord record = ProductChangeRecordMapper.map(
                "d", null, new Document("_id", id)
        );

        assertTrue(record.value().contains("\"op\": \"d\""));
        assertTrue(record.value().contains("\"before\""));
        assertTrue(record.value().contains("65f123456789abcdef012345"));
    }

    @Test
    void rejectsEventsWithoutDocumentKeysOrFullDocuments() {
        assertThrows(
                IllegalArgumentException.class,
                () -> ProductChangeRecordMapper.map("c", new Document(), null)
        );
        assertThrows(
                IllegalArgumentException.class,
                () -> ProductChangeRecordMapper.map("u", null, new Document("_id", "id"))
        );
    }
}
