package com.levin.commons.baseline;

import com.levin.commons.dao.*;
import com.levin.commons.dao.support.JpaDaoImpl;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.parallel.Isolated;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceProperties;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/** 使用独立连接和 PostgreSQL 临时表，不修改应用表。 */
@Isolated
@DirtiesContext
@ActiveProfiles("dev")
@SpringBootTest(classes = GuideDatabase.Config.class, properties = {
        "spring.jpa.hibernate.ddl-auto=none", "spring.jpa.generate-ddl=false",
        "spring.jpa.properties.hibernate.query.hql.json_functions_enabled=true",
        "com.levin.commons.service.support.DefaultSpringMvcEnumFormatterConfiguration.enabled=false",
        "com.levin.commons.service.support.DefaultSpringMvcJsonDeserializerConfiguration.enabled=false"
})
abstract class GuideDatabase {
    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    @EntityScan(basePackageClasses = GuideDatabase.class)
    static class Config {
        @Bean
        GuideBaselineTest.Confirmation confirmation(SimpleDao dao) {
            return new GuideBaselineTest.Confirmation(dao);
        }

        @Bean
        JpaDao dao() {
            return new JpaDaoImpl();
        }

        @Bean
        SingleConnectionDataSource dataSource(DataSourceProperties properties) {
            return new SingleConnectionDataSource(properties.getUrl(), properties.getUsername(),
                    properties.getPassword(), true);
        }
    }

    @Entity @Table(name = "guide_material")
    public static class Material {
        @Id public Long id;
        public String tenant, name, code, prodOrg, prodUser, salesOrg, salesUser, creator;
        public Boolean enabled;
        @JdbcTypeCode(SqlTypes.JSON) public Map<String, Object> profile;
        @JdbcTypeCode(SqlTypes.JSON) public Map<String, Object> history;
    }

    @Entity @Table(name = "guide_int_item")
    public static class IntItem {
        @Id public Integer id;
        public String name, tenant;
        public Boolean enabled;
    }

    @Entity @Table(name = "guide_text_item")
    public static class TextItem {
        @Id public String id;
        public String name, tenant;
        public Boolean enabled;
    }

    @Entity @Table(name = "guide_order")
    public static class Purchase {
        @Id public Long id;
        public String tenant, org, status;
        public BigDecimal amount;
        public Boolean deleted, vip;
        public Integer revision;
        public String memo;
        @JdbcTypeCode(SqlTypes.JSON) public List<Map<String, Object>> events;
    }

    @Entity @Table(name = "guide_org")
    public static class Organization {
        @Id public Long id;
        public String tenant, code, name;
    }

    @Entity @Table(name = "guide_log")
    public static class OrderLog {
        @Id public Long id;
        public String action;
    }

    @Autowired SimpleDao dao;
    @Autowired SingleConnectionDataSource source;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;

    private MandatoryConditionProvider previous;

    @BeforeEach
    void seed() {
        previous = MandatoryConditions.getProvider();
        new ResourceDatabasePopulator(new ClassPathResource("guide6/fixtures.sql")).execute(source);
        var tenant = MandatoryCondition.ofBranches(List.of(Map.of("tenant", List.of("T1"))));
        MandatoryConditions.setProvider((type, action) -> type == Material.class || type == Purchase.class || type == Organization.class
                || type == IntItem.class || type == TextItem.class
                ? tenant : MandatoryCondition.unrestricted());
    }

    @AfterEach
    void restoreScope() {
        MandatoryConditions.setProvider(previous);
    }
}
