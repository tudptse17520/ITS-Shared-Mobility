#!/usr/bin/env bash
set -euo pipefail

export DB_URL="${ITS_TEST_DB_URL:?Set ITS_TEST_DB_URL to the disposable CI database}"
export DB_USERNAME="${ITS_TEST_DB_USERNAME:?Set ITS_TEST_DB_USERNAME}"
export DB_PASSWORD="${ITS_TEST_DB_PASSWORD:?Set ITS_TEST_DB_PASSWORD}"
export DB_DRIVER="${ITS_TEST_DB_DRIVER:-com.microsoft.sqlserver.jdbc.SQLServerDriver}"
export APP_PORT=18080
export ITS_DEMO_SEED=false
export ITS_BOOTSTRAP_ADMIN_ENABLED=false
export DB_BASELINE_EXISTING_SCHEMA=false

java -jar target/its-shared-mobility-0.0.1-SNAPSHOT.jar > target/migration-check.log 2>&1 &
api_pid=$!
trap 'kill "$api_pid" 2>/dev/null || true' EXIT

for ((attempt = 0; attempt < 60; attempt++)); do
    if curl --silent --fail http://localhost:18080/actuator/health/readiness > /dev/null; then
        echo "Flyway migration and application readiness passed."
        exit 0
    fi
    kill -0 "$api_pid" 2>/dev/null || break
    sleep 2
done

tail -n 40 target/migration-check.log
exit 1
