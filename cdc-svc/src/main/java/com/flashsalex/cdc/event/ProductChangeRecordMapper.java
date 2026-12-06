package com.flashsalex.cdc.event;

import org.bson.Document;

public final class ProductChangeRecordMapper {

    private ProductChangeRecordMapper() {
    }

    public static ProductChangeRecord map(
            String operation,
            Document fullDocument,
            Document documentKey
    ) {
        if (documentKey == null || documentKey.isEmpty()) {
            throw new IllegalArgumentException("MongoDB change event has no document key");
        }

        String key = new Document("_id", documentKey.get("_id")).toJson();
        Document event = new Document("op", operation);
        if ("d".equals(operation)) {
            event.append("before", documentKey);
        } else {
            if (fullDocument == null) {
                throw new IllegalArgumentException(
                        "MongoDB change event has no full document for operation " + operation
                );
            }
            event.append("after", fullDocument);
        }
        return new ProductChangeRecord(key, event.toJson());
    }
}
