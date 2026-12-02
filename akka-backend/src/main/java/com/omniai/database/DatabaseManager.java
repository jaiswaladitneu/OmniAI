package com.omniai.database;

import java.io.InputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;

public final class DatabaseManager {

    private final String databaseUrl;

    // Initialize the database manager
    public DatabaseManager(String databaseUrl) {
        this.databaseUrl = databaseUrl;
    }

    // Establish a new SQLite connection
    public Connection getConnection() throws SQLException {

        Connection connection =
                DriverManager.getConnection(databaseUrl);

        try (Statement statement = connection.createStatement()) {

            // Enable foreign key constraints
            statement.execute("PRAGMA foreign_keys = ON");

            // Wait up to 5 seconds if the database is locked
            statement.execute("PRAGMA busy_timeout = 5000");

            return connection;

        } catch (SQLException exception) {
            connection.close();
            throw exception;
        }
    }

    // Initialize the database and create tables
    public void initialize() throws SQLException, IOException {

        try (
            InputStream inputStream = getClass()
                    .getResourceAsStream("/db/schema.sql")
        ) {

            if (inputStream == null) {
                throw new IOException(
                        "Database schema file not found"
                );
            }

            String schema = new String(
                    inputStream.readAllBytes(),
                    StandardCharsets.UTF_8
            );

            // Remove SQL comments
            schema = schema.replaceAll("(?m)--.*$", "");

            try (
                Connection connection = getConnection();
                Statement statement = connection.createStatement()
            ) {

                // Enable Write-Ahead Logging
                statement.execute("PRAGMA journal_mode = WAL");

                connection.setAutoCommit(false);

                try {

                    // Execute each SQL statement
                    for (String sql : schema.split(";")) {

                        if (!sql.isBlank()) {
                            statement.execute(sql.trim());
                        }
                    }

                    connection.commit();

                } catch (SQLException exception) {

                    connection.rollback();
                    throw exception;
                }
            }
        }
    }
}