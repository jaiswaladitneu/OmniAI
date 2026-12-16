package com.omniai.repository;

import com.omniai.actors.ConversationActor.Turn;
import com.omniai.database.DatabaseManager;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executor;

/**
 * Durable chat history. All calls run on the given executor, which must be
 * single-threaded: that keeps every write in the order the actors issued
 * it (for example a reset followed by a new turn), without locks.
 */
public final class ConversationRepository {

    /** History loaded for a session, plus the next free sequence number. */
    public record LoadedHistory(List<Turn> turns, long nextSeq) {}

    private final DatabaseManager databaseManager;
    private final Executor executor;

    public ConversationRepository(DatabaseManager databaseManager, Executor executor) {
        this.databaseManager = databaseManager;
        this.executor = executor;
    }

    /** Most recent {@code limit} messages, oldest first. */
    public CompletionStage<LoadedHistory> loadSession(String sessionId, int limit) {
        return CompletableFuture.supplyAsync(() -> {
            String sql = """
                SELECT seq, role, content FROM conversation_messages
                WHERE session_id = ?
                ORDER BY seq DESC
                LIMIT ?
                """;
            try (Connection connection = databaseManager.getConnection();
                 PreparedStatement statement = connection.prepareStatement(sql)) {
                statement.setString(1, sessionId);
                statement.setInt(2, limit);
                List<Turn> turns = new ArrayList<>();
                long maxSeq = -1;
                try (ResultSet rows = statement.executeQuery()) {
                    while (rows.next()) {
                        maxSeq = Math.max(maxSeq, rows.getLong("seq"));
                        turns.add(new Turn(rows.getString("role"), rows.getString("content")));
                    }
                }
                Collections.reverse(turns);
                return new LoadedHistory(turns, maxSeq + 1);
            } catch (Exception error) {
                throw new IllegalStateException("Cannot load session " + sessionId, error);
            }
        }, executor);
    }

    /** Store one completed turn (user + assistant) atomically. */
    public CompletionStage<Void> appendTurn(
        String sessionId, long seq, String userContent, String assistantContent
    ) {
        return CompletableFuture.runAsync(() -> {
            String sql = """
                INSERT INTO conversation_messages (session_id, seq, role, content, created_at)
                VALUES (?, ?, ?, ?, ?)
                """;
            try (Connection connection = databaseManager.getConnection()) {
                connection.setAutoCommit(false);
                try (PreparedStatement statement = connection.prepareStatement(sql)) {
                    String now = Instant.now().toString();
                    insert(statement, sessionId, seq, "user", userContent, now);
                    insert(statement, sessionId, seq + 1, "assistant", assistantContent, now);
                    statement.executeBatch();
                    connection.commit();
                } catch (Exception error) {
                    connection.rollback();
                    throw error;
                }
            } catch (Exception error) {
                throw new IllegalStateException("Cannot store turn for " + sessionId, error);
            }
        }, executor);
    }

    public CompletionStage<Void> deleteSession(String sessionId) {
        return CompletableFuture.runAsync(() -> {
            try (Connection connection = databaseManager.getConnection();
                 PreparedStatement statement = connection.prepareStatement(
                     "DELETE FROM conversation_messages WHERE session_id = ?")) {
                statement.setString(1, sessionId);
                statement.executeUpdate();
            } catch (Exception error) {
                throw new IllegalStateException("Cannot delete session " + sessionId, error);
            }
        }, executor);
    }

    private static void insert(
        PreparedStatement statement, String sessionId, long seq,
        String role, String content, String createdAt
    ) throws Exception {
        statement.setString(1, sessionId);
        statement.setLong(2, seq);
        statement.setString(3, role);
        statement.setString(4, content);
        statement.setString(5, createdAt);
        statement.addBatch();
    }
}
