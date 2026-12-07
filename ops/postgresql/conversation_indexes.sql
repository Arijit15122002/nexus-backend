-- Run with autocommit after the application schema exists.
CREATE INDEX CONCURRENTLY IF NOT EXISTS messages_conversation_created_id_idx
    ON messages (conversation_id, created_at DESC, id DESC);

CREATE INDEX CONCURRENTLY IF NOT EXISTS memory_summaries_conversation_embedded_idx
    ON memory_summaries (conversation_id)
    WHERE embedding IS NOT NULL;
