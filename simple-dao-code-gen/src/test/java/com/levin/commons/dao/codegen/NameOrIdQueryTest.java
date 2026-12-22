package com.levin.commons.dao.codegen;

import com.levin.commons.dao.TargetOption;
import com.levin.commons.dao.annotation.misc.ForceSplitCondition;
import com.levin.commons.dao.codegen.model.ClassModel;
import com.levin.commons.dao.codegen.model.FieldModel;
import com.levin.commons.dao.domain.NamedObject;
import com.levin.commons.dao.support.SelectDaoImpl;
import com.levin.commons.service.domain.Identifiable;
import com.levin.commons.rbac.RbacDataAttrGroup;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.persistence.*;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.hibernate.cfg.AvailableSettings;
import org.hibernate.resource.jdbc.spi.StatementInspector;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.*;

import static com.levin.commons.dao.codegen.GeneratedScopeJpaExecutionTest.*;
import static org.junit.jupiter.api.Assertions.*;

public class NameOrIdQueryTest {
    @MappedSuperclass
    public abstract static class Row implements NamedObject, Identifiable {
        public String name;
        public Boolean enabled;
        public String getName() { return name; }
    }

    @Entity public static class TextRow extends Row {
        @Id public String id;
        public String getId() { return id; }
    }
    @Entity public static class IntRow extends Row {
        @Id public Integer id;
        public Integer getId() { return id; }
    }
    @Entity public static class LongRow extends Row {
        @Id public Long id;
        public Long getId() { return id; }
    }

    static class ExistingSearch extends TextRow {
        public List<String> containsNameOrIdList;
    }

    @RbacDataAttrGroup(name = "名称权限", attrList = "name")
    @RbacDataAttrGroup(name = "身份权限", attrList = "id")
    static class RestrictedRow extends TextRow {}

    @Test
    void existingFieldWinsAndCombinedQueryKeepsBothPermissionGroups() {
        assertFalse(new ClassModel(ExistingSearch.class).setFieldModels(fields(ExistingSearch.class))
                .supportsNameOrIdSearch());
        var restricted = new ClassModel(RestrictedRow.class).setFieldModels(fields(RestrictedRow.class));
        assertTrue(restricted.supportsNameOrIdSearch());
        var groups = restricted.nameOrIdRbacAnnotations("id");
        assertEquals(2, groups.size());
        assertTrue(groups.stream().anyMatch(group -> group.contains("名称权限")));
        assertTrue(groups.stream().anyMatch(group -> group.contains("身份权限")));
    }

    private static List<FieldModel> fields(Class<?> type) {
        return Arrays.stream(type.getFields()).map(f -> new FieldModel(type).setField(f)
                .setName(f.getName()).setType(f.getType()).setTypeName(f.getType().getSimpleName())
                .setTitle(f.getName()).setSchemaDescUseConstRef(false).setPk(f.isAnnotationPresent(Id.class))).toList();
    }

    @Test
    void skipInvalidKeys() {
        var fields = fields(TextRow.class);
        var model = new ClassModel(TextRow.class).setFieldModels(fields);
        assertTrue(model.supportsNameOrIdSearch());
        assertFalse(new ClassModel(Object.class).setFieldModels(fields).supportsNameOrIdSearch());
        assertFalse(new ClassModel(TextRow.class).setFieldModels(fields.stream().filter(FieldModel::isPk).toList())
                .supportsNameOrIdSearch());
        fields.stream().filter(f -> f.getName().equals("name")).findFirst().orElseThrow().setPk(true);
        assertFalse(model.supportsNameOrIdSearch());
        fields.stream().filter(f -> f.getName().equals("id")).findFirst().orElseThrow().setPk(false);
        assertFalse(model.supportsNameOrIdSearch());
    }

    private static void render(Path dir, List<Path> sources, Class<?> type) throws Exception {
        String name = type.getSimpleName();
        var fields = fields(type);
        Map<String,Object> params = new HashMap<>();
        params.put("packageName", "probe.req");
        params.put("modulePackageName", "probe");
        params.put("entityClassPackage", type.getPackageName());
        params.put("entityClassName", type.getCanonicalName());
        params.put("entityName", name);
        params.put("entityTitle", name);
        params.put("servicePackageName", "probe.services");
        params.put("className", "Query" + name + "Req");
        params.put("reqExtendClass", "BaseReq");
        params.put("serialVersionUID", "1");
        params.put("fields", fields);
        params.put("pkField", fields.stream().filter(FieldModel::isPk).findFirst().orElseThrow());
        params.put("importList", Set.of("jakarta.persistence.Id"));
        params.put("classModel", new ClassModel(type).setFieldModels(fields));
        Path file = dir.resolve("probe/req/Query" + name + "Req.java");
        ServiceModelCodeGenerator.genFileByTemplate(ServiceModelCodeGenerator.QUERY_EVT_FTL, params, file.toString());
        sources.add(file);
        sources.add(write(dir, name + "Info.java", "package probe.services.info; public class " + name + "Info {}"));
    }

    @Test
    void executeGeneratedQueries(@TempDir Path dir) throws Exception {
        var types = List.of(TextRow.class, IntRow.class, LongRow.class);
        List<Path> sources = new ArrayList<>();
        sources.add(write(dir, "EntityConst.java", "package probe.entities; public class EntityConst { public static final String QUERY_ACTION=\"查询\", BIZ_NAME=\"示例\"; }"));
        sources.add(write(dir, "BaseReq.java", "package probe.services.commons.req; public class BaseReq {}"));
        for (var type : types) render(dir, sources, type);
        compileSources(dir, sources);
        List<String> sql = new ArrayList<>();
        var registry = new StandardServiceRegistryBuilder()
                .applySetting(AvailableSettings.URL, "jdbc:h2:mem:name_or_id")
                .applySetting(AvailableSettings.HBM2DDL_AUTO, "create-drop")
                .applySetting(AvailableSettings.STATEMENT_INSPECTOR, (StatementInspector) s -> { sql.add(s); return s; })
                .build();
        var metadata = new MetadataSources(registry);
        types.forEach(metadata::addAnnotatedClass);
        try (var factory = metadata.buildMetadata().buildSessionFactory();
             var loader = new URLClassLoader(new URL[]{dir.resolve("compiled").toUri().toURL()}, getClass().getClassLoader());
             var session = factory.openSession()) {
            for (var type : types) {
                String matchedId = type == TextRow.class ? "A-12034-X" : "12034";
                session.beginTransaction();
                for (int id : List.of(12034, 88, 203, 99)) {
                    Row row = type.getConstructor().newInstance();
                    var key = type.getField("id");
                    key.set(row, key.getType().getConstructor(String.class).newInstance(id == 12034 ? matchedId : String.valueOf(id)));
                    row.name = id == 88 || id == 203 ? "测试材料" : "其他";
                    row.enabled = id != 203;
                    session.persist(row);
                }
                session.getTransaction().commit();
                session.clear();
                var req = loader.loadClass("probe.req.Query" + type.getSimpleName() + "Req");
                var search = req.getDeclaredField("containsNameOrIdList");
                assertNull(search.getAnnotation(ForceSplitCondition.class));
                assertEquals("多个名称或ID模糊匹配", search.getAnnotation(Schema.class).description());
                for (List<String> words : List.of(List.of("测试", type == TextRow.class ? "A-12" : "203"), List.of("0203"), List.<String>of())) {
                    Object request = req.getConstructor().newInstance();
                    req.getMethod("setContainsNameOrIdList", List.class).invoke(request, words);
                    req.getMethod("setEnabled", Boolean.class).invoke(request, true);
                    var builder = new SelectDaoImpl<>(miniDao(), false, type, req.getAnnotation(TargetOption.class).alias());
                    builder.appendByQueryObj(request);
                    String hql = builder.genFinalStatement();
                    if (!words.isEmpty() && type != TextRow.class) {
                        String alias = req.getAnnotation(TargetOption.class).alias();
                        assertTrue(hql.contains("cast(" + alias + ".id as String)"), hql);
                    }
                    var values = builder.genFinalParamList().stream().filter(v -> !(v instanceof Map)).toList();
                    for (int i = 0; i < values.size(); i++) hql = hql.replaceFirst(":\\?", "?" + (i + 1));
                    var query = session.createQuery(hql, type);
                    for (int i = 0; i < values.size(); i++) query.setParameter(i + 1, values.get(i));
                    var ids = query.getResultList().stream().map(r -> Objects.toString(r.getId())).sorted().toList();
                    String actual = sql.get(sql.size() - 1).toLowerCase(Locale.ROOT);
                    assertEquals(words.size() * 2, actual.split(" like ").length - 1, actual);
                    assertEquals(!words.isEmpty() && type != TextRow.class, actual.contains("cast("), actual);
                    List<String> expected = switch (words.size()) {
                        case 0 -> List.of(matchedId, "88", "99");
                        case 1 -> List.of();
                        default -> List.of(matchedId, "88");
                    };
                    assertEquals(expected.stream().sorted().toList(), ids, actual + values);
                }
            }
        } finally {
            StandardServiceRegistryBuilder.destroy(registry);
        }
    }
}
