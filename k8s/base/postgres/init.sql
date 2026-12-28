-- Copy of docker/postgres/init.sql (Kustomize may only read files inside k8s/base).
-- Runs once, on the first start of an EMPTY data volume (docker-entrypoint-initdb.d).
-- One Postgres server, one database per service (database-per-service pattern).
CREATE DATABASE customer;
CREATE DATABASE notification;
CREATE DATABASE assistant;   -- assistant-service (needs the pgvector extension, see the db image)
