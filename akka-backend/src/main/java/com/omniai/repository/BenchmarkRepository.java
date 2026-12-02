
package com.omniai.repository;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import com.omniai.database.DatabaseManager;
import com.omniai.models.BenchmarkModels.*;

import java.sql.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public final class BenchmarkRepository {

    private final DatabaseManager databaseManager;
    private final ObjectMapper objectMapper;

    public BenchmarkRepository(DatabaseManager databaseManager) {
        this.databaseManager = databaseManager;
        this.objectMapper = new ObjectMapper();
    }

    // Save a new experiment or update an existing experiment
    public void saveExperiment(
            BenchmarkExperiment experiment
    ) throws Exception {

        String sql = """
            INSERT INTO benchmark_experiments (
                id, name, config_json, status,
                progress_json, summaries_json,
                created_at, completed_at,
                duration_ms, error
            )
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)

            ON CONFLICT(id) DO UPDATE SET
                name = excluded.name,
                config_json = excluded.config_json,
                status = excluded.status,
                progress_json = excluded.progress_json,
                summaries_json = excluded.summaries_json,
                completed_at = excluded.completed_at,
                duration_ms = excluded.duration_ms,
                error = excluded.error
            """;

        try (Connection connection =
                     databaseManager.getConnection()) {

            connection.setAutoCommit(false);

            try (PreparedStatement statement =
                         connection.prepareStatement(sql)) {

                statement.setString(1, experiment.id());

                statement.setString(
                        2, experiment.config().name()
                );

                statement.setString(
                        3, toJson(experiment.config())
                );

                statement.setString(4, experiment.status());

                statement.setString(
                        5, toJson(experiment.progress())
                );

                statement.setString(
                        6, toJson(experiment.summaries())
                );

                statement.setString(
                        7, experiment.createdAt()
                );

                statement.setString(
                        8, experiment.completedAt()
                );

                if (experiment.durationMs() == null) {
                    statement.setNull(9, Types.BIGINT);
                } else {
                    statement.setLong(
                            9, experiment.durationMs()
                    );
                }

                statement.setString(10, experiment.error());

                statement.executeUpdate();

                // Persist individual inference runs
                saveRuns(
                        connection,
                        experiment.id(),
                        experiment.runs()
                );

                connection.commit();

            } catch (Exception exception) {

                connection.rollback();
                throw exception;
            }
        }
    }

    // Save inference runs without inserting duplicates
    private void saveRuns(
            Connection connection,
            String experimentId,
            List<BenchmarkRun> runs
    ) throws Exception {

        String sql = """
            INSERT INTO benchmark_runs (
                id, experiment_id, model,
                quantization, prompt, response,
                repetition, is_warmup, metrics_json,
                status, error, timestamp
            )
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT(id) DO NOTHING
            """;

        try (PreparedStatement statement =
                     connection.prepareStatement(sql)) {

            for (BenchmarkRun run : runs) {

                statement.setString(1, run.id());
                statement.setString(2, experimentId);
                statement.setString(3, run.model());

                statement.setString(
                        4, run.quantization().name()
                );

                statement.setString(5, run.prompt());
                statement.setString(6, run.response());
                statement.setInt(7, run.repetition());

                statement.setInt(
                        8, run.isWarmup() ? 1 : 0
                );

                statement.setString(
                        9, toJson(run.metrics())
                );

                statement.setString(10, run.status());
                statement.setString(11, run.error());
                statement.setString(12, run.timestamp());

                statement.addBatch();
            }

            statement.executeBatch();
        }
    }

    // Retrieve one experiment by its ID
    public Optional<BenchmarkExperiment> findById(
            String experimentId
    ) throws Exception {

        String sql = """
            SELECT *
            FROM benchmark_experiments
            WHERE id = ?
            """;

        try (
            Connection connection =
                    databaseManager.getConnection();

            PreparedStatement statement =
                    connection.prepareStatement(sql)
        ) {

            statement.setString(1, experimentId);

            try (ResultSet result = statement.executeQuery()) {

                if (result.next()) {

                    return Optional.of(
                            mapExperiment(connection, result)
                    );
                }

                return Optional.empty();
            }
        }
    }

    // Retrieve all historical experiments
    public List<BenchmarkExperiment> findAll()
            throws Exception {

        String sql = """
            SELECT *
            FROM benchmark_experiments
            ORDER BY created_at DESC
            """;

        List<BenchmarkExperiment> experiments =
                new ArrayList<>();

        try (
            Connection connection =
                    databaseManager.getConnection();

            PreparedStatement statement =
                    connection.prepareStatement(sql);

            ResultSet result = statement.executeQuery()
        ) {

            while (result.next()) {

                experiments.add(
                        mapExperiment(connection, result)
                );
            }
        }

        return experiments;
    }

    // Retrieve all inference runs for an experiment
    private List<BenchmarkRun> findRuns(
            Connection connection,
            String experimentId
    ) throws Exception {

        String sql = """
            SELECT *
            FROM benchmark_runs
            WHERE experiment_id = ?
            ORDER BY rowid ASC
            """;

        List<BenchmarkRun> runs = new ArrayList<>();

        try (PreparedStatement statement =
                     connection.prepareStatement(sql)) {

            statement.setString(1, experimentId);

            try (ResultSet result = statement.executeQuery()) {

                while (result.next()) {

                    BenchmarkRun run = new BenchmarkRun(

                        result.getString("id"),
                        result.getString("model"),

                        Quantization.valueOf(
                            result.getString("quantization")
                        ),

                        result.getString("prompt"),
                        result.getString("response"),
                        result.getInt("repetition"),

                        result.getInt("is_warmup") == 1,

                        fromJson(
                            result.getString("metrics_json"),
                            BenchmarkMetrics.class
                        ),

                        result.getString("status"),
                        result.getString("error"),
                        result.getString("timestamp")
                    );

                    runs.add(run);
                }
            }
        }

        return runs;
    }

    // Convert a database record into a Java experiment
    private BenchmarkExperiment mapExperiment(
            Connection connection,
            ResultSet result
    ) throws Exception {

        String experimentId = result.getString("id");

        BenchmarkConfig config = fromJson(
                result.getString("config_json"),
                BenchmarkConfig.class
        );

        BenchmarkProgress progress = fromJson(
                result.getString("progress_json"),
                BenchmarkProgress.class
        );

        String summariesJson =
                result.getString("summaries_json");

        List<BenchmarkSummary> summaries =
                summariesJson == null
                ? List.of()
                : objectMapper.readValue(
                    summariesJson,
                    new TypeReference<
                        List<BenchmarkSummary>
                    >() {}
                );

        if (summaries == null) {
            summaries = List.of();
        }

        Long durationMs = result.getLong("duration_ms");

        if (result.wasNull()) {
            durationMs = null;
        }

        return new BenchmarkExperiment(
                experimentId,
                config,
                result.getString("status"),
                findRuns(connection, experimentId),
                summaries,
                progress,
                result.getString("created_at"),
                result.getString("completed_at"),
                durationMs,
                result.getString("error")
        );
    }

    // Delete an experiment and its associated runs
    public boolean deleteExperiment(
            String experimentId
    ) throws SQLException {

        String sql = """
            DELETE FROM benchmark_experiments
            WHERE id = ?
            """;

        try (
            Connection connection =
                    databaseManager.getConnection();

            PreparedStatement statement =
                    connection.prepareStatement(sql)
        ) {

            statement.setString(1, experimentId);

            return statement.executeUpdate() > 0;
        }
    }

    // Convert a Java object into JSON
    private String toJson(Object object) throws Exception {

        return object == null
                ? null
                : objectMapper.writeValueAsString(object);
    }

    // Convert JSON into a Java object
    private <T> T fromJson(
            String json,
            Class<T> type
    ) throws Exception {

        return json == null
                ? null
                : objectMapper.readValue(json, type);
    }
}
