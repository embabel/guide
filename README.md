<a href="https://hub.embabel.com"><img align="left" src="logo.png" width="240"></a>

### **Embabel Guide : Chat and MCP Server**

![Build](https://github.com/embabel/embabel-agent/actions/workflows/maven.yml/badge.svg) [![Embabel](https://img.shields.io/badge/Embabel-Agent_Framework-6C3483?style=for-the-badge)](https://github.com/embabel/embabel-agent) ![Java](https://img.shields.io/badge/java-%23ED8B00.svg?style=for-the-badge&logo=openjdk&logoColor=white) ![Spring](https://img.shields.io/badge/spring-%236DB33F.svg?style=for-the-badge&logo=spring&logoColor=white) ![Apache Maven](https://img.shields.io/badge/Apache%20Maven-C71A36?style=for-the-badge&logo=Apache%20Maven&logoColor=white) ![ChatGPT](https://img.shields.io/badge/chatGPT-74aa9c?style=for-the-badge&logo=openai&logoColor=white) ![Docker](https://img.shields.io/badge/docker-%230db7ed.svg?style=for-the-badge&logo=docker&logoColor=white)

<br clear="left"/>

Guide exposes resources relating to the Embabel Agent Framework, such
as documentation, relevant blogs and other content, and up-to-the-minute API information.

Use Guide in one of the following ways: 

- Via a chat server (WebSocket/STOMP) for custom front-ends
- Via an MCP server for integration with Claude Desktop, Claude Code and
  other MCP clients
- Via spring shell

> **Note:** The chat server and Spring Shell conflict with each other. By default, the chat server is enabled. To use
> Spring Shell instead, uncomment the relevant lines in `pom.xml`.

----

This repository is the backend for [Embabel Hub](https://hub.embabel.com) — the Guide powers the
natural-language "Talk to the Docs" experience there.

## Links

- [Embabel Hub](https://hub.embabel.com) — talk to the docs, powered by this Guide
- [Embabel Agent Framework](https://github.com/embabel/embabel-agent)

<p align="center">
  <a href="https://www.youtube.com/watch?v=hY6ZFMIJdd4" target="_blank">
    <img src="./guide-demo.png" alt="The Voice, The Word, and The Wheel" width="700">
  </a>
</p>


**Blog:** [The Voice, The Word, and The Wheel](https://medium.com/embabel/the-voice-the-word-and-the-wheel-d6e2ef2ab26e) — adding voice interaction (TTS/STT) to the Guide with Deepgram, a narrator agent, and natural-language commands.

----

## Running Guide

Run Guide on bare metal: a JDK and Maven wrapper on your machine, beside a database. This is the recommended way to
run it, for development and for local MCP use. [Docker](#docker) is there too, but it doesn't build Guide for you.

### What you need

- **A JDK from 21 to 25.** The jar is Java 21 bytecode; CI builds and tests on 21 and 25. Maven comes with the
  repository (`./mvnw`), and the build runs a Gradle step (`codegen-gradle`, through its own wrapper) to generate code:
  neither needs installing.
- **A database.** By default Guide runs on **Postgres 14 or later with the
  [pgvector](https://github.com/pgvector/pgvector) extension**. Neo4j, FalkorDB, Memgraph and Oracle 23ai work too,
  each under its own Spring profile: see [Switching the Graph Database](#switching-the-graph-database).
- **An LLM provider key**, for chat from local or MCP clients: at least one of `OPENAI_API_KEY`, `ANTHROPIC_API_KEY`,
  `MISTRAL_API_KEY` or `DEEPSEEK_API_KEY` (looked for in that order). A hub or web deployment can leave them unset:
  its users bring their own keys (BYOK) in **Settings → Integrations**.

Embeddings are made on your machine with ONNX (`all-MiniLM-L6-v2`): Guide downloads the model, about 90 MB, to
`~/.embabel/models` on its first start, and needs no key for it.

### 1. Start the database

Postgres, run however you like, as long as it has pgvector. With Docker, the compose file has one ready (Postgres 17
with pgvector), which creates the `guide` user and database:

```bash
docker compose --profile postgres up -d
```

On a Postgres you installed yourself, create the user and database Guide connects as (the defaults are below), and
install pgvector. On its first start Guide creates the `vector` and `pg_trgm` extensions in that database; if its user
isn't allowed to, create them once as a superuser (`CREATE EXTENSION vector; CREATE EXTENSION pg_trgm;`).

### 2. Set the environment

Guide reads these settings from environment variables. The Postgres profile reads:

| Variable            | Default     |
|---------------------|-------------|
| `POSTGRES_HOST`     | `localhost` |
| `POSTGRES_PORT`     | `5432`      |
| `POSTGRES_USERNAME` | `guide`     |
| `POSTGRES_PASSWORD` | `brahmsian` |
| `POSTGRES_DATABASE` | `guide`     |

and, whatever the database:

| Variable                     | What it's for                                                                    |
|------------------------------|----------------------------------------------------------------------------------|
| `OPENAI_API_KEY` (or another provider's key) | The server's LLM, as above                                       |
| `EMBABEL_KEY_SECRET`         | Recommended: the AES key for users' BYOK keys, base64 of exactly 32 bytes (`openssl rand -base64 32`). Without it Guide makes a new key at each start, and keys encrypted before a restart can't be decrypted after it |
| `GUIDE_CORS_ALLOWED_ORIGINS` | More origins a browser front-end may call from (comma-separated), added to the built-in list: local dev ports and the embabel.com hosts (`WebConfig`) |

```bash
export OPENAI_API_KEY=sk-your-key-here
export EMBABEL_KEY_SECRET=$(openssl rand -base64 32)
```

`./mvnw` and `java` don't read a `.env` file: export the variables in your shell. (`.env` is read by Docker Compose
and by the ingest scripts in [`scripts/`](scripts/README.md), which run Guide on Neo4j.)

### 3. Run Guide

```bash
./mvnw spring-boot:run
```

or build the jar and run that:

```bash
./mvnw -DskipTests package
java --enable-native-access=ALL-UNNAMED -jar target/guide-0.1.0-SNAPSHOT.jar
```

(`--enable-native-access` quiets the warning newer JDKs give when ONNX Runtime and the tokenizer load their native
libraries. On JDK 25, `--sun-misc-unsafe-memory-access=allow` quiets Netty's too, as in the `Dockerfile`.
`./mvnw spring-boot:run` passes neither, so it shows those warnings: they're harmless.)

Guide listens on port `1337`, and runs on the `postgres` profile unless told otherwise
(`spring.profiles.active` in `application.yml`). To run on another database, name its profile:
`./mvnw spring-boot:run -Dspring-boot.run.profiles=neo4j`, or `java -Dspring.profiles.active=neo4j -jar ...`. Add the
`local` profile for statement logging while developing (`./mvnw spring-boot:run -Dspring-boot.run.profiles=local,postgres`):
it logs users' messages, so never on a deployment.

On its first start Guide makes its tables and indexes (see
[What Guide does to its database at startup](#what-guide-does-to-its-database-at-startup)). The database starts with
no content: fill it with an ingest ([Loading data](#loading-data)).

### 4. Check it's up

```bash
curl http://localhost:1337/api/v1/data/stats
curl -i --max-time 3 http://localhost:1337/sse   # MCP: Content-Type: text/event-stream
```

----

## Loading data

```bash
curl -X POST http://localhost:1337/api/v1/data/load-references
```

To see stats on data, make a GET request or browse to http://localhost:1337/api/v1/data/stats

RAG content storage uses the `ChunkingContentElementRepository` interface from the `embabel-agent-rag-core` library. The backend is `GraphObjectManagerStore` from `embabel-agent-rag-graph`, on whichever graph database the active profile points at. You can plug in other backends by providing a different `ChunkingContentElementRepository` bean.

### Docs version

Guide answers from one version of the Embabel docs at a time, read page by page from Embabel Hub. The version is set in `application.yml`:

```yaml
guide:
  content:
    versioned:
      version: 1.5.4
      site:                                  # read like any other site (see Sites below)
        sitemap: https://hub.embabel.com/sitemap.xml
        include:
          - https://hub.embabel.com/**
      version-url: https://hub.embabel.com/docs-version.txt
    supplementary:
      - https://medium.com/...   # blog posts and other material that belongs to no version
```

The setting does three things:

- **The hub follows it.** embabel-hub's `convert-docs` converts embabel-agent's AsciiDoc at the tag of `version`, read from this file on `main`, and opens a pull request with the pages. Its deploy writes each page as markdown beside it (`/reference/flow.md`, `scripts/export-markdown.mjs` in embabel-hub), a sitemap of them, and `docs-version.txt`, the version the pages were converted at.
- **At ingestion**, the hub's pages are read once `version-url` says they're at `version`, and every chunk is given a `version` property: `version` for the hub's pages, and `supplementary` for everything else (`VersionChunkTransformer`). When the hub says another version (it hasn't deployed the new version's pages yet), none of its pages is ingested, the failure is listed among the failed URLs, and the seed export fails rather than ship a seed without the docs.
- **At search**, chat and the MCP tools only see chunks whose `version` is `version` or `supplementary` (`ChatActions.versionFilter` and `McpToolExportConfiguration`). With no `version` there is no filter.

So a new version goes out in order: change `version` on `main`, merge the hub's docs pull request (its deploy publishes the pages and `docs-version.txt`), then ingest (`load-references`, or the daily `export-seed`). Until the new version is ingested, the store holds only chunks of the old one, the filter hides them all, and Guide answers from the supplementary material alone. The same holds for a seeded database, such as the one in the `embabel/hub` image: its chunks have to carry the version Guide is configured with.

Choosing the version per user or per request is not built: the filter is fixed when the application starts.

### Sites

A site is ingested page by page, each page a document under its own URL, so search results link to the page itself:

```yaml
guide:
  content:
    sites:
      - sitemap: https://drivine.org/sitemap-index.xml
        include:
          - https://drivine.org/jvm/**
        exclude:
          - https://drivine.org/jvm/license/
```

At ingestion the sitemap gives the pages (a sitemap index is followed to its sitemaps), and those the patterns select are fetched from the markdown the site serves beside each page: `/jvm/testing/` from `/jvm/testing.md` (`SitePages`, `MarkdownSiblingFetcher`). The markdown has no sidebar, header or footer to fill the store with, and its headings become the document's sections. A heading written with its page anchor, `## Testing {#testing}` (both sites write them), gives its section that URL, and each chunk takes its section's URL as `url`, the link search results show the model (`SectionUrlChunkTransformer`). Site pages are read by Guide's own markdown reader (`SiteMarkdownReader`), which also skips `#` lines inside code: a stopgap until embabel-agent's parser does both (embabel/embabel-agent#2221). The site has to serve that markdown: drivine.org writes it at build time (`website/src/pages/[...slug].md.ts` in liberation-data/drivine), as does Embabel Hub. A page whose markdown comes back as HTML, as a site that serves its app at every path answers a missing page, fails. The pages of `sites` are supplementary material, searched whatever the docs version. A sitemap that can't be read is listed among the failed URLs, and the other sources still load.

The stamp is stored on the chunk as `metadata.version`. To see what a store holds:

```cypher
MATCH (c:Chunk) RETURN c.`metadata.version` AS version, count(*) AS chunks
```

Chunks ingested before Guide moved to `GraphObjectManagerStore` carry the stamp as a plain `version` property instead. The filter does not read that, so those chunks match no version and are hidden from search: a store that old has to be ingested again, whatever version it holds.

Guide's content is kept in step by the Export Seed Database workflow here, which ingests the configured version into a fresh database each day and sends the export to embabel-hub as a pull request. It makes two seeds: one for Postgres (`scripts/export-postgres-seed.sh`, loaded by `seed/postgres/apply.sql`), which the hub applies to prod's Cloud SQL when the pull request is merged; and one for Neo4j, which the all-in-one `embabel/hub` image loads at start. GitHub disables a scheduled workflow after 60 days without activity in the repository, and the seed then goes stale without anything failing: check that the workflow is still enabled when coming back to this project.

## Switching the Graph Database

`GraphObjectManagerStore` (from `embabel-agent-rag-graph`) supports five backends: **Neo4j**, **FalkorDB**, **Memgraph**, **Oracle 23ai** and **Postgres** (the default, and what production runs on). The active backend is selected by Spring profile in `src/main/resources/application.yml` — each profile sets `database.dataSources.neo.type`, and Drivine speaks to whichever engine that names.

| Backend  | Profile    | Default port | Compose profile |
|----------|------------|--------------|-----------------|
| Postgres (default) | `postgres` | `5432`       | `postgres`      |
| Neo4j    | `neo4j`    | `7687` (bolt)| `neo4j`         |
| FalkorDB | `falkordb` | `6379`       | `falkordb`      |
| Memgraph | `memgraph` | `7688` (bolt)| `memgraph`      |
| Oracle 23ai ![New](https://img.shields.io/badge/NEW-ff3e00?style=flat-square) | `oracle` | `1521`       | `oracle`        |

[embabel-chat-store](https://github.com/embabel/embabel-chat-store) and [embabel-agent-rag-graph](https://github.com/embabel/embabel-agent-rag-graph) (see [`GraphObjectManagerStore`](https://github.com/embabel/embabel-agent-rag-graph/blob/main/src/main/kotlin/com/embabel/agent/rag/graph/GraphObjectManagerStore.kt)) use Drivine's `StatelessGraphObjectManager`, which generates openCypher in each engine's dialect, SQL/PGQ for Oracle, or plain SQL for Postgres.

Running on Postgres is the path in [Running Guide](#running-guide).

### Switching at startup

Change `spring.profiles.active` in `application.yml`, or override at launch:

```bash
# Neo4j
./mvnw spring-boot:run -Dspring-boot.run.profiles=neo4j

# FalkorDB
./mvnw spring-boot:run -Dspring-boot.run.profiles=falkordb

# Memgraph
./mvnw spring-boot:run -Dspring-boot.run.profiles=memgraph

# Oracle
./mvnw spring-boot:run -Dspring-boot.run.profiles=oracle

# Postgres (the default)
./mvnw spring-boot:run

# The jar, on another backend
java -Dspring.profiles.active=neo4j -jar target/guide-*.jar
```

### Starting the matching container

```bash
docker compose --profile neo4j   up -d   # or falkordb / memgraph / oracle / postgres
```

Memgraph maps host port `7688` → container `7687` to avoid clashing with Neo4j, so you can run them side-by-side. FalkorDB uses Redis protocol on `6379`.

Oracle runs from `gvenzl/oracle-free:23-faststart` and wants about 2 GB of memory; give Docker enough, or the container is killed while it starts. On first start the image creates the application user, and the `oracle` Spring profile connects as it. The profile reads all of these; compose reads the port, username and password:

| Variable          | Default     |
|-------------------|-------------|
| `ORACLE_HOST`     | `localhost` |
| `ORACLE_PORT`     | `1521`      |
| `ORACLE_USERNAME` | `guide`     |
| `ORACLE_PASSWORD` | `brahmsian` |
| `ORACLE_SERVICE`  | `FREEPDB1`  |

The user is created only when the `oracle_data` volume is new: after changing the username or password, stop the container and remove its volume (`docker rm -f embabel-oracle && docker volume rm guide_oracle_data`, which deletes the Oracle data), or create the user yourself. `docker compose down -v` would remove the Neo4j volume as well. Guide makes its tables on startup, and the RAG store is filled by an ingest as on any other backend.

Postgres runs from `pgvector/pgvector:pg17`: Postgres 17 with the pgvector extension, which vector search uses. On first start the image creates the user and its database, and the `postgres` Spring profile connects as that user. On startup Guide makes its tables in that database, and the `vector` and `pg_trgm` extensions (pg_trgm backs full-text search). Compose reads the same `POSTGRES_PORT`, `POSTGRES_USERNAME`, `POSTGRES_PASSWORD` and `POSTGRES_DATABASE` as the profile (see [Set the environment](#2-set-the-environment)).

As with Oracle, the user and database are created only when the `postgres_data` volume is new: after changing them, stop the container and remove its volume (`docker rm -f embabel-postgres && docker volume rm guide_postgres_data`, which deletes the Postgres data), or create them yourself.

### What Guide does to its database at startup

On Postgres and Oracle, Drivine keeps the graph in tables (`drivine_node`, `drivine_edge` and a few more), and Guide brings them up to date each time it starts, with no step by hand:

- **The tables and the store layout.** Drivine makes the graph's tables on a new database, and on Postgres adds what its current store layout (17) adds to an existing one: a function, `drivine_list_text`, and the layout in `drivine_node`'s comment. See [store layout 17](https://drivine.org/store-layout/17/).
- **A database Guide wrote before Drivine 0.8.0** (every Guide before its move to Drivine 10, which ran on 0.6.0) holds its values in store layout 1, which Drivine 10 refuses (Drivine's value layouts, 1 and 2, are not the `drivine:N` mark of its tables) on its first connection. Guide migrates such a database as it starts, before anything else opens it (`StoreLayoutUpgrade`): a dry run first, then Drivine's `StoreLayoutMigration`, which rewrites each row once, its dates and moments as Drivine now holds them. It logs each step under `Store layout of database 'neo'`. A dry run that finds a declared value not of its kind, keys that may collide, or a graph it can't migrate, or a migration that doesn't finish, stops the startup with the report and, for a dry run, nothing changed; a migration cut short is resumed by the next start. A float or date no fragment declares (one an ingest's reader put in a chunk's metadata, say) is kept as layout 1 held it, and logged as a candidate: look for those lines in the log of the first start. A database already migrated, or new, is left as it is. `guide.store-layout.migrate-on-startup: false` turns this off. Nothing else may write to the graph while it is migrated: see [Drivine's guide](https://github.com/liberation-data/drivine4j/blob/main/docs/19-migrating-a-store-layout.md).
- **Indexes and constraints.** Drivine's schema manager ensures those Guide declares (`GuideSchemaConfig`), the chat store's, and one over each fragment's id; the RAG store makes its own. A missing one is made, and one of another shape is reported as drift, failing startup, never changed.

So the database user Guide connects as needs to create and alter the graph's tables, indexes and functions: on Postgres, CREATE on the schema and ownership of the graph's tables, as the user that made them has; on Oracle, the graph's owner with the RESOURCE role. Each runs on a connection of its own that commits as it goes. The pool needs room for two connections at once while a migration runs.

### Browsing data

- **Neo4j**: http://localhost:7474/browser/ (user `neo4j`, password `brahmsian`)
- **FalkorDB**: http://localhost:3001 (FalkorDB Browser, started with the `falkordb` compose profile)
- **Memgraph**: connect via [Memgraph Lab](https://memgraph.com/lab) to `bolt://localhost:7688`
- **Oracle**: SQL*Plus in the container. Nodes are rows of `drivine_node`, with their labels and properties as JSON, and relationships are rows of `drivine_edge`:

  ```bash
  docker exec -it embabel-oracle sqlplus guide/brahmsian@FREEPDB1
  ```

  ```sql
  select count(*) from drivine_node where json_exists(labels, '$[*]?(@ == "Chunk")');
  ```
- **Postgres**: psql in the container. The tables are as on Oracle, with `labels` and `props` as `jsonb`:

  ```bash
  docker exec -it embabel-postgres psql -U guide -d guide
  ```

  ```sql
  select count(*) from drivine_node where labels @> '["Chunk"]';
  ```

## Viewing and Deleting Data

On Neo4j (for the other stores, see [Browsing data](#browsing-data)): go to the Neo Browser at http://localhost:7474/browser/

Log in with username `neo4j` and password `brahmsian` (or your custom password if you set one).

To delete all data run the following query:

```cypher

MATCH (n:ContentElement)
DETACH DELETE n
```

## Exposing MCP Tools

Starting the server will expose MCP tools on `http://localhost:1337/sse`.

### Verifying With MCP Inspector (Optional)

An easy way to verify the tools are exposed and experiment with calling them is by running the MCP inspector:

```bash
npx @modelcontextprotocol/inspector
```

Within the inspector UI, connect to `http://localhost:1337/sse`.

## Consuming Embabel MCP Server Tools

- [Claude Desktop](#claude-desktop)
- [Claude Code](#claude-code)
- [Codex](#codex)
- [Cursor](#cursor)
- [Antigravity](#antigravity)
- [Copilot CLI](#copilot-cli)

### Verifying the Server is Running

Before configuring a client, confirm the server is up and returning SSE headers:

```bash
curl -i --max-time 3 http://localhost:1337/sse
```

If you're running the server on a different port (for example `1338`), update the URL accordingly.

### Claude Desktop

Add this stanza to `claude_desktop_config.json`:

```yml
{
  "mcpServers": {

    "embabel-dev": {
      "command": "npx",
      "args": [
        "-y",
        "mcp-remote",
        "http://localhost:1337/sse",
        "--transport",
        "sse-only"
      ]
    },
                  ...
  }
```

See [Connect Local Servers](https://modelcontextprotocol.io/docs/develop/connect-local-servers) for detailed
documentation.

You should create a [Project](https://www.anthropic.com/news/projects) to ensure that Claude knows its purpose and how
to use tools.
See [claude_project.md](docs/claude_project.md) for suggested content.

### Claude Code

If you're using Claude Code, adding the Embabel MCP server will
powerfully augment its capabilities for working on Embabel applications
and helping you learn Embabel.

```bash
claude mcp add embabel --transport sse http://localhost:1337/sse
```

Within the Claude Code shell, type `/mcp` to test the connection. Choose the number of the `embabel` server to check its
status.

Start via `claude --debug` to see more logging.

See [Claude Code MCP documentation](https://code.claude.com/docs/en/mcp) for further information.

#### Auto-Approving Embabel MCP Tools

By default, Claude Code asks for confirmation before running MCP tools. When you accept a tool with "Yes, don't ask
again", Claude Code saves that permission to your local `.claude/settings.local.json` file (which is auto-ignored by
git).

**Note:** Wildcards do not work for MCP tool permissions. Each tool must be approved individually or listed explicitly
in your settings.

**Tool naming:** By default, `guide.toolPrefix` is empty, so MCP tools are exposed with their original names (e.g.,
`mcp__embabel__docs_vectorSearch`). You can set a custom prefix in your application configuration to namespace your
tools.

See [Claude Code Permission Modes](https://code.claude.com/docs/en/iam#permission-modes) for detailed documentation on
how permissions work.

### Codex

Create or update `.codex/config.toml` and add the following MCP server entry:

```toml
[mcp_servers.embabel_guide]
command = "npx"
args = ["-y", "mcp-remote", "http://localhost:1337/sse", "--transport", "sse-only"]
startup_timeout_sec = 60
tool_timeout_sec = 120
```

### Cursor

#### Configuration

Cursor MCP config (Linux):

- `~/.cursor/mcp.json`

Example (recommended: use `mcp-remote` as a stdio bridge for SSE):

```json
{
  "mcpServers": {
    "embabel-dev": {
      "command": "npx",
      "args": [
        "-y",
        "mcp-remote",
        "http://localhost:1337/sse",
        "--transport",
        "sse-only"
      ]
    }
  }
}
```

#### Reload to Reconnect

If you start the server after Cursor is already running, or if the server was temporarily down, Cursor may not
automatically respawn the MCP process. In Cursor:

- **Command Palette** → **Developer: Reload Window**

You should then see the MCP server listed with tools enabled:

![Cursor Installed MCP Servers](images/cursor-mcp-installed-servers.svg)

### Antigravity

#### Configuration

- Open the MCP store via the "..." dropdown at the top of the editor's agent panel.
- Click on "Manage MCP Servers"
- Click on "View raw config"
- Modify the mcp_config.json with Embabel MCP server configuration.

```json
{
  "mcpServers": {
    "embabel-dev": {
      "command": "npx",
      "args": [
        "-y",
        "mcp-remote",
        "http://localhost:1337/sse",
        "--transport",
        "sse-only"
      ]
    }
  }
}
```

Follow the official instructions for the troubleshooting.
https://antigravity.google/docs/mcp#connecting-custom-mcp-servers

### Copilot CLI

#### Configuration

- Modify the $HOME/.copilot/mcp-config.json with Embabel MCP server configuration

```json
{
  "mcpServers": {
    "embabel-dev": {
      "type": "sse",
      "url": "http://localhost:1337/sse",
      "tools": [
        "*"
      ]
    }
  }
}
```

## Writing a Client

The backend supports any client via WebSocket (for real-time chat) and REST (for authentication).

### WebSocket Chat API

**Endpoint:** `ws://localhost:1337/ws`

Uses STOMP protocol over WebSocket with SockJS fallback. Any STOMP client library works (e.g., `@stomp/stompjs` for
JavaScript, `stomp.py` for Python).

**Authentication:** Pass an optional JWT token as a query parameter:

```
ws://localhost:1337/ws?token=<JWT>
```

If no token is provided, an anonymous user is created automatically.

#### STOMP Channels

| Direction | Destination             | Purpose                       |
|-----------|-------------------------|-------------------------------|
| Subscribe | `/user/queue/messages`  | Receive chat responses        |
| Subscribe | `/user/queue/status`    | Receive typing/status updates |
| Publish   | `/app/chat.sendToJesse` | Send message to AI bot        |
| Publish   | `/app/presence.ping`    | Keep-alive (send every 30s)   |

#### Message Formats

**Sending a message:**

```json
{
  "body": "your message here"
}
```

**Receiving a message:**

```json
{
  "id": "550e8400-e29b-41d4-a716-446655440000",
  "content": "response text",
  "userId": "bot:jesse",
  "userName": "Jesse",
  "timestamp": "2025-12-16T10:30:00Z"
}
```

**Receiving a status update:**

```json
{
  "fromUserId": "bot:jesse",
  "status": "typing"
}
```

### REST API

CORS is open (`*`), no special headers required beyond `Content-Type: application/json`.

#### Authentication Endpoints

**Register:**

```
POST /api/hub/register
{
  "userDisplayName": "Jane Doe",
  "username": "jane",
  "userEmail": "jane@example.com",
  "password": "secret",
  "passwordConfirmation": "secret"
}
```

**Login:**

```
POST /api/hub/login
{ "username": "jane", "password": "secret" }

Response:
{ "token": "eyJhbG...", "userId": "...", "username": "jane", ... }
```

**List Personas:**

```
GET /api/hub/personas
```

**Update Persona** (requires auth):

```
PUT /api/hub/persona/mine
Authorization: Bearer <JWT>
{ "persona": "persona_name" }
```

### Example: Minimal JavaScript Client

```javascript
import {Client} from '@stomp/stompjs';
import SockJS from 'sockjs-client';

const client = new Client({
    webSocketFactory: () => new SockJS('http://localhost:1337/ws'),
    onConnect: () => {
        // Subscribe to responses
        client.subscribe('/user/queue/messages', (frame) => {
            const message = JSON.parse(frame.body);
            console.log('Received:', message.content);
        });

        // Send a message
        client.publish({
            destination: '/app/chat.sendToJesse',
            body: JSON.stringify({body: 'Hello!'})
        });
    }
});

client.activate();
```

For a fully-fledged client, see [hub.embabel.com](https://hub.embabel.com).

## Docker

Docker runs Guide on Neo4j in containers. It isn't the recommended way to run Guide ([Running Guide](#running-guide)
is), and it doesn't build Guide: you build the jar on your machine first, so you need the JDK anyway.

### What the Dockerfile does

The [`Dockerfile`](Dockerfile) is a single stage, a runtime image only. It:

- starts from `eclipse-temurin:25-jre-jammy` (Ubuntu, not Alpine: ONNX Runtime needs `libstdc++`);
- installs `curl` and downloads the ONNX embedding model (`all-MiniLM-L6-v2`) into the image;
- copies **`guide-app.jar` from the repository root**, which you have to put there (it's in `.gitignore`);
- runs it with `java -jar`, port `1337` exposed.

So a fresh clone doesn't build until the jar is in place: `COPY guide-app.jar` fails with no such file. Build it and
copy it there first:

```bash
./mvnw -DskipTests package
cp target/guide-0.1.0-SNAPSHOT.jar guide-app.jar
```

Rebuild and copy again after each change, or the image keeps the old jar.

### Start (Docker Compose)

The `guide` service is in the `java` compose profile and depends on `neo4j`, which is in the `neo4j` profile, so
name both (with `--profile java` alone Compose refuses the project: `service "guide" depends on undefined service
"neo4j"`):

```bash
docker compose --profile neo4j --profile java up --build -d
```

The `guide` container runs on the `neo4j` Spring profile (`SPRING_PROFILES_ACTIVE=neo4j` in `compose.yaml`), against
the `neo4j` container.

#### Running Neo4j only

To run Guide on bare metal against Neo4j in Docker (the `neo4j` Spring profile), start only Neo4j:

```bash
docker compose up neo4j -d
```

Naming a service starts it whatever its profile. Plain `docker compose up -d` starts nothing: every service is in a
profile.

#### Port conflicts

If port `1337` is already in use, override the exposed port:

```bash
GUIDE_PORT=1338 docker compose --profile neo4j --profile java up --build -d
```

This maps container port `1337` → host port `1338`, so MCP SSE becomes:

- `http://localhost:1338/sse`

#### Compose config overrides

Docker Compose supports environment variable overrides. You can set them inline (shown below) or put them in a local
`.env` file next to `compose.yaml` (Docker Compose auto-loads it).

- **`GUIDE_PORT`**: override host port mapping (default `1337`)
- **`OPENAI_API_KEY`**: the server's LLM key, passed into the `guide` container
- **`NEO4J_VERSION` / `NEO4J_USERNAME` / `NEO4J_PASSWORD`**: Neo4j settings (optional)

#### LLM API key

`compose.yaml` passes only `OPENAI_API_KEY` into the `guide` container. `ANTHROPIC_API_KEY`, `MISTRAL_API_KEY`,
`DEEPSEEK_API_KEY` and `EMBABEL_KEY_SECRET` don't reach it, even when set in `.env`: add them to the service's
`environment` to use them.

1. **Create a `.env` file** next to `compose.yaml`:

```bash
OPENAI_API_KEY=sk-your-key-here
```

2. **Or pass it inline**:

```bash
OPENAI_API_KEY=sk-... docker compose --profile neo4j --profile java up --build -d
```

#### Verify MCP

```bash
PORT=${GUIDE_PORT:-1337}
curl -i --max-time 3 "http://localhost:${PORT}/sse"
```

You should see `Content-Type: text/event-stream` and an `event:endpoint` line.

#### Stop

```bash
docker compose --profile neo4j --profile java down --remove-orphans
```

### Environment Variables

What the `neo4j` and `guide` services read (the other stores' services read their own, such as `POSTGRES_*` and `ORACLE_*`: see `compose.yaml`):

| Variable           | Default                        | Description                                      |
|--------------------|--------------------------------|--------------------------------------------------|
| `GUIDE_PORT`       | `1337`                         | Host port for the `guide` container              |
| `NEO4J_VERSION`    | `2025.10.1-community-bullseye` | Neo4j Docker image tag                           |
| `NEO4J_USERNAME`   | `neo4j`                        | Neo4j username                                   |
| `NEO4J_PASSWORD`   | `brahmsian`                    | Neo4j password                                   |
| `NEO4J_HTTP_PORT`  | `7474`                         | Neo4j HTTP port                                  |
| `NEO4J_BOLT_PORT`  | `7687`                         | Neo4j Bolt port                                  |
| `NEO4J_HTTPS_PORT` | `7473`                         | Neo4j HTTPS port                                 |
| `OPENAI_API_KEY`   | (optional)                     | OpenAI API key, passed into the `guide` container |

Example:

```bash
NEO4J_PASSWORD=mysecretpassword OPENAI_API_KEY=sk-... GUIDE_PORT=1338 docker compose --profile neo4j --profile java up --build -d
```

## Testing

### Prerequisites

Tests require the following:

1. **LLM API Key**: Set at least one provider key in your environment before running tests:

```bash
export OPENAI_API_KEY=sk-your-key-here
```

2. **Neo4j**, and **Docker** for the Postgres tests: See the [Local vs CI Testing](#local-vs-ci-testing) section below.

3. **A JDK between 21 and 25**. The build targets Java 21 bytecode, so the resulting jar
   runs on any JRE 21+, but it builds on anything up to 25 — CI runs the suite on both 21
   and 25. If you raise `<java.version>` in the pom, note that Kotlin must be 2.3.0+ to
   target 25 at all, and the `codegen-gradle` Kotlin version has to move with it.

### Local vs CI Testing

The test suite uses Neo4j, which can be provided in two ways:

| Mode                  | `USE_LOCAL_NEO4J` | How Neo4j is provided                       | Best for                           |
|-----------------------|-------------------|---------------------------------------------|------------------------------------|
| **CI (default)**      | unset/`false`     | Testcontainers spins up Neo4j automatically | GitHub Actions, fresh environments |
| **Local development** | `true`            | You run Neo4j via Docker Compose            | Faster iteration                   |

#### For Local Development

For faster test runs during development, use a local Neo4j instance:

1. **Start Neo4j**:

```bash
docker compose up neo4j -d
```

2. **Run tests with `USE_LOCAL_NEO4J=true`**:

```bash
export OPENAI_API_KEY=sk-your-key-here
USE_LOCAL_NEO4J=true ./mvnw test
```

Or add to your shell profile for persistence:

```bash
export USE_LOCAL_NEO4J=true
```

#### For CI

Leave `USE_LOCAL_NEO4J` unset (the default). GitHub Actions uses Testcontainers to automatically spin up Neo4j.

#### Postgres tests

The `*PostgresTest` classes rerun the store tests on Postgres. They start Postgres with pgvector in a Testcontainer
whatever `USE_LOCAL_NEO4J` says, so `./mvnw test` needs Docker even with a local Neo4j.

### Running Tests

```bash
./mvnw test
```

All tests should pass, including:

- Hub API controller tests
- User service tests
- Neo4j repository tests
- **MCP Security regression tests** (verifies `/sse` and `/mcp` endpoints are not blocked by Spring Security)

## Miscellaneous

Sometimes (for example if your IDE crashes) you will be left with an orphaned server process and won't be able to
restart.
To kill the server:

```aiignore
lsof -ti:1337 | xargs kill -9
```
