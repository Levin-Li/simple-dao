package com.levin.commons.baseline;

import com.levin.commons.dao.JpaDao;
import com.levin.commons.dao.SimpleDao;
import com.levin.commons.dao.support.JpaDaoImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** PostgreSQL 临时表只对单连接可见。并发用独立 H2 库和两个真实事务复用同一个增量请求。 */
@Isolated
@DirtiesContext
@SpringBootTest(classes = GuideOptimisticLockTest.Config.class, properties = {
        "spring.jpa.database=H2", "spring.jpa.hibernate.ddl-auto=none", "spring.jpa.generate-ddl=false",
        "com.levin.commons.service.support.DefaultSpringMvcEnumFormatterConfiguration.enabled=false",
        "com.levin.commons.service.support.DefaultSpringMvcJsonDeserializerConfiguration.enabled=false"
})
class GuideOptimisticLockTest {
    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    @EntityScan(basePackageClasses = GuideDatabase.class)
    static class Config {
        @Bean JpaDao dao() { return new JpaDaoImpl(); }

        @Bean(destroyMethod = "shutdown")
        org.springframework.jdbc.datasource.embedded.EmbeddedDatabase dataSource() {
            return new EmbeddedDatabaseBuilder().setType(EmbeddedDatabaseType.H2).generateUniqueName(true).build();
        }
    }

    @Autowired SimpleDao dao;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;

    @Test
    void u12_onlyOneConcurrentIncrementCanWin() throws Exception {
        jdbc.execute("create table guide_order(id bigint primary key, status varchar(20), amount decimal(12,2), revision integer)");
        jdbc.update("insert into guide_order values (1, 'PAID', 20.00, 7)");
        var bothRead = new CyclicBarrier(2);
        var workers = Executors.newFixedThreadPool(2);
        try {
            var first = workers.submit(() -> increment(bothRead, "5.25"));
            var second = workers.submit(() -> increment(bothRead, "9.75"));
            boolean firstWon = first.get(20, TimeUnit.SECONDS);
            boolean secondWon = second.get(20, TimeUnit.SECONDS);
            assertNotEquals(firstWon, secondWon, "同一版本应恰好成功一次");
            assertEquals(8, jdbc.queryForObject("select revision from guide_order", Integer.class));
            assertEquals(new BigDecimal(firstWon ? "25.25" : "29.75"),
                    jdbc.queryForObject("select amount from guide_order", BigDecimal.class));
        } finally {
            workers.shutdownNow();
            assertTrue(workers.awaitTermination(10, TimeUnit.SECONDS));
        }
    }

    private boolean increment(CyclicBarrier bothRead, String delta) {
        return tx.execute(status -> {
            int version = jdbc.queryForObject("select revision from guide_order where id=1", Integer.class);
            assertEquals(7, version);
            try {
                bothRead.await(10, TimeUnit.SECONDS);
            } catch (Exception e) {
                throw new IllegalStateException("两个事务未能同步读取旧版本", e);
            }
            return dao.singleUpdateByQueryObj(new GuideAdvancedBaselineTest.AdjustAmount(1L, version, delta));
        });
    }
}
