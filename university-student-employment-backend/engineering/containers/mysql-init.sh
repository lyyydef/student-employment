#!/usr/bin/env bash
(
    set -Eeuo pipefail
    if [[ ! $APP_DATABASE_PASSWORD =~ ^[a-fA-F0-9]{32,64}$ || ! $MIGRATION_DATABASE_PASSWORD =~ ^[a-fA-F0-9]{32,64}$ ]]; then
        echo 'Application and migration passwords must each contain 32–64 generated hexadecimal characters.' >&2
        exit 1
    fi
    MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql --protocol=socket --user=root <<SQL
CREATE USER 'employment_runtime'@'%' IDENTIFIED BY '$APP_DATABASE_PASSWORD';
CREATE USER 'employment_migrator'@'%' IDENTIFIED BY '$MIGRATION_DATABASE_PASSWORD';
GRANT SELECT, INSERT, UPDATE, DELETE ON employment_platform.* TO 'employment_runtime'@'%';
GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, DROP, INDEX, REFERENCES
    ON employment_platform.* TO 'employment_migrator'@'%';
SQL
)
