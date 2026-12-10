// Delete data
// You have been warned!


// Delete all ingested content
MATCH(c:ContentElement)
DETACH DELETE c;

MATCH (n)
DETACH DELETE n;

// The RAG store's search indexes. Guide makes the Chunk ones again when it next
// starts; entity search makes the entity ones when it first needs them.
DROP INDEX Chunk_text_fulltext IF EXISTS;

DROP INDEX Chunk_embedding_vector IF EXISTS;

DROP INDEX embabel_entity_fulltext_index IF EXISTS;

DROP INDEX embabel_entity_index IF EXISTS;
