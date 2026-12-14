-- The deprecated ChatMemory API is no longer used: conversations live in ai_session / ai_session_event (V2).
-- Existing conversations were copied over before this migration was added.
DROP TABLE IF EXISTS spring_ai_chat_memory;
