// Useful admin queries

SHOW VECTOR INDEXES;


// Requires admin privileges
CALL apoc.schema.nodes() YIELD name, type
WHERE type = "VECTOR"
WITH collect(name) AS vectorIndexes
UNWIND vectorIndexes AS indexName
CALL apoc.cypher.doIt("DROP INDEX `" + indexName + "`", {}) YIELD value
RETURN count(*) AS droppedIndexes



CALL db.index.vector.queryNodes('Chunk_embedding_vector', 10, $embeddings)
YIELD node AS chunk, score
  WHERE score >= $similarityThreshold
RETURN chunk.text AS text, chunk.id AS id,
       score
  ORDER BY score DESC

CALL db.index.fulltext.queryNodes('Chunk_text_fulltext', 'the PromptRunner interface')
YIELD node AS chunk, score
  WHERE score >= .8
RETURN chunk.text AS text, chunk.id AS id,
       score
  ORDER BY score DESC