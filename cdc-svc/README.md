# CDC Service

CDC Service watches the MongoDB `products` collection and publishes changes to
the Kafka topic `flashsalex.flashsalex-products.products`. It emits the
Debezium-compatible event envelope consumed by Search Service, including
product snapshots, inserts, updates, replacements, and deletes.

The product MongoDB deployment must be a replica set for change streams to
work. The Docker Compose stack configures a single-node replica set. A startup
snapshot also publishes existing product documents so the search index can be
populated from the current product catalog.

Kafka-acknowledged resume tokens are persisted in the product database's
`cdc_checkpoints` collection. If a process stops after Kafka accepts an event
but before MongoDB stores its resume token, the event can be delivered again;
Search indexes products by ID, making replay safe.
