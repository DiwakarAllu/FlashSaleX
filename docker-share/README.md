# FlashSaleX Docker bundle

This folder contains Compose configuration and instructions. The image archive
is intentionally not stored in Git: it is about 2.5 GB and exceeds GitHub's
per-file limit. Transfer the archive separately from this folder.

On a machine with the FlashSaleX images loaded, create the archive with:

```sh
docker save apache/kafka:4.1.1 docker.elastic.co/elasticsearch/elasticsearch:9.4.8 \
  flashsalex/api-gateway:local flashsalex/cart-svc:local flashsalex/checkout-svc:local \
  flashsalex/inventory-svc:local flashsalex/notification-svc:local flashsalex/order-svc:local \
  flashsalex/payment-svc:local flashsalex/product-svc:local flashsalex/search-svc:local \
  flashsalex/user-svc:local mongo:8 mysql:8.4 postgres:17 | gzip -1 > flashsalex-images.tar.gz
```

This needs roughly 2.5 GB of free space. Keep the generated archive outside the
Git repository and send it alongside this folder.

## Run on another machine

1. Install Docker Engine and the Docker Compose plugin.
2. Load all bundled images:

   ```sh
   docker load --input flashsalex-images.tar.gz
   ```

3. Create a local environment file and replace the placeholders with credentials
   unique to that machine:

   ```sh
   cp .env.docker.example .env.docker
   ```

   Generate `JWT_SECRET` with `openssl rand -base64 32`.
4. Start the stack:

   ```sh
   docker compose --env-file .env.docker up -d
   ```

   The API Gateway is available at `http://localhost:8080`.
5. To stop the stack while keeping its database data:

   ```sh
   docker compose --env-file .env.docker down
   ```

The bundle does not contain application data or credentials. Never include a
real `.env.docker` file when sharing this folder. The Compose project creates
named database volumes on the receiving machine.
