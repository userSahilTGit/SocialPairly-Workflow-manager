package com.SocialPairly_Workflow_Manager.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * {@code ddl-auto=update} never drops an existing unique index. Phone uniqueness is
 * enforced in application code so {@code app.sms.allow-shared-phone-numbers} can allow
 * the same number on more than one account.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class PhoneNumberUniqueIndexDropper implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(PhoneNumberUniqueIndexDropper.class);

    private final DataSource dataSource;

    public PhoneNumberUniqueIndexDropper(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    @Override
    public void run(ApplicationArguments args) {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        try {
            Set<String> indexNames = uniquePhoneIndexNames(jdbc);
            for (String indexName : indexNames) {
                dropIndex(jdbc, indexName);
                log.info("Dropped unique index {} on users_details.phone_number", indexName);
            }
        } catch (Exception e) {
            log.warn("Could not drop unique index on users_details.phone_number: {}", e.getMessage());
        }
    }

    private Set<String> uniquePhoneIndexNames(JdbcTemplate jdbc) {
        boolean mysql = isMySql();
        String sql = mysql
                ? "SELECT INDEX_NAME FROM INFORMATION_SCHEMA.STATISTICS "
                + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'users_details' "
                + "AND COLUMN_NAME = 'phone_number' AND NON_UNIQUE = 0"
                : "SELECT INDEX_NAME FROM INFORMATION_SCHEMA.INDEXES "
                + "WHERE UPPER(TABLE_NAME) = 'USERS_DETAILS' AND UPPER(COLUMN_NAME) = 'PHONE_NUMBER' "
                + "AND NON_UNIQUE = FALSE";
        List<String> names = jdbc.query(sql, (rs, rowNum) -> rs.getString(1));
        Set<String> unique = new LinkedHashSet<>();
        for (String name : names) {
            if (name == null || name.isBlank()) {
                continue;
            }
            if ("PRIMARY".equalsIgnoreCase(name)) {
                continue;
            }
            unique.add(name);
        }
        return unique;
    }

    private void dropIndex(JdbcTemplate jdbc, String indexName) {
        String quoted = indexName.replace("`", "");
        if (isMySql()) {
            jdbc.execute("ALTER TABLE users_details DROP INDEX `" + quoted + "`");
            return;
        }
        jdbc.execute("DROP INDEX IF EXISTS " + quoted);
    }

    private boolean isMySql() {
        try (Connection connection = dataSource.getConnection()) {
            String product = connection.getMetaData().getDatabaseProductName();
            return product != null && product.toLowerCase(Locale.ROOT).contains("mysql");
        } catch (Exception e) {
            return false;
        }
    }
}
