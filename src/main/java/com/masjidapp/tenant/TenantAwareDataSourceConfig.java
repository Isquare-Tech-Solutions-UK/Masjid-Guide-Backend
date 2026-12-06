package com.masjidapp.tenant;

import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.datasource.DelegatingDataSource;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;

/**
 * Wraps the DataSource so every connection handed out carries the current
 * masjid in Postgres session settings. The row-level security policies in the
 * baseline migration read them:
 * <ul>
 *   <li>{@code app.masjid_id} - the current masjid, or empty.</li>
 *   <li>{@code app.rls_bypass} - 'on' only for root work.</li>
 * </ul>
 * This is a safety net under Hibernate's own tenant filter: it also covers
 * native SQL and anything that loads by id.
 */
@Configuration
public class TenantAwareDataSourceConfig {

    @Bean
    public static BeanPostProcessor tenantAwareDataSourcePostProcessor() {
        return new BeanPostProcessor() {
            @Override
            public Object postProcessAfterInitialization(Object bean, String beanName) {
                if (bean instanceof DataSource dataSource && !(bean instanceof TenantAwareDataSource)) {
                    return new TenantAwareDataSource(dataSource);
                }
                return bean;
            }
        };
    }

    static final class TenantAwareDataSource extends DelegatingDataSource {

        private static final String SQL =
                "SELECT set_config('app.masjid_id', ?, false), set_config('app.rls_bypass', ?, false)";

        TenantAwareDataSource(DataSource target) {
            super(target);
        }

        @Override
        public Connection getConnection() throws SQLException {
            return apply(super.getConnection());
        }

        @Override
        public Connection getConnection(String username, String password) throws SQLException {
            return apply(super.getConnection(username, password));
        }

        private Connection apply(Connection connection) throws SQLException {
            String masjid = TenantContext.currentMasjidId().map(Object::toString).orElse("");
            String bypass = TenantContext.isRoot() ? "on" : "off";
            try (PreparedStatement statement = connection.prepareStatement(SQL)) {
                statement.setString(1, masjid);
                statement.setString(2, bypass);
                statement.execute();
            } catch (SQLException ex) {
                connection.close();
                throw ex;
            }
            return connection;
        }
    }
}
