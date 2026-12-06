# FlashSaleX Docker bundle

This folder runs the published FlashSaleX service images from the public
`diwakarallu` Docker Hub namespace, using distinct repositories such as
`diwakarallu/flashsalex-user-svc:v1` to avoid collisions with other projects.
The Compose file pulls the service images and required infrastructure images
directly; no image archive or source build is needed.

The complete stack now includes CDC Service, which streams MongoDB product
changes to Search through Kafka. Before this bundle can start the complete
stack, publish the new `cdc-svc` image and an updated `search-svc` image with
the Kafka listener and matching product topic configuration.

## Run on another machine

1. Install Docker Engine and the Docker Compose plugin.
2. Create a local environment file and replace the placeholders with credentials
   unique to that machine:

   ```sh
   cp .env.docker.example .env.docker
   ```

   Generate `JWT_SECRET` with `openssl rand -base64 32`.
3. Pull the published images and start the stack:

   ```sh
   docker compose --env-file .env.docker pull
   docker compose --env-file .env.docker up -d
   ```

   The API Gateway is available at `http://localhost:8080`.
4. To stop the stack while keeping its database data:

   ```sh
   docker compose --env-file .env.docker down
   ```

The bundle does not contain application data or credentials. Never include a
real `.env.docker` file when sharing this folder. The Compose project creates
named database volumes on the receiving machine.
