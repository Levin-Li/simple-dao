package com.levin.commons.dao.codegen;

import com.github.javaparser.ParserConfiguration.LanguageLevel;
import com.github.javaparser.StaticJavaParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class Java17SourceParsingTest {
    @TempDir Path directory;
    private static final String SOURCE = "package sample; import java.util.List; class Example { boolean test(Object value) { return value instanceof String text && text.isEmpty(); } }";

    @Test
    void parsesJava17SourcesWithoutChangingHostConfiguration() throws Exception {
        LanguageLevel original = StaticJavaParser.getParserConfiguration().getLanguageLevel();
        try {
            // 用较旧的宿主级别确认生成器解析不依赖或修改宿主配置。
            StaticJavaParser.getParserConfiguration().setLanguageLevel(LanguageLevel.JAVA_11);
            Path source = directory.resolve("sample/Example.java");
            Files.createDirectories(source.getParent());
            Files.writeString(source, SOURCE);
            assertTrue(ServiceModelCodeGenerator.parseSrcFile(directory.toFile()).containsKey("sample.Example"));
            String optimized = ImportOptimizer.optimizeImports("Example.java", SOURCE);
            assertFalse(optimized.contains("import java.util.List"));
            assertTrue(optimized.contains("instanceof String text"));
            assertEquals(LanguageLevel.JAVA_11, StaticJavaParser.getParserConfiguration().getLanguageLevel());
        } finally {
            StaticJavaParser.getParserConfiguration().setLanguageLevel(original);
        }
    }

    @Test
    void parsesRecordsAndSwitchExpressions() {
        String source = "package sample; record Item(int n) {} class Choices { int f(int n) { return switch (n) { case 1 -> 2; default -> 3; }; } }";
        var unit = CodegenJavaParser.parse(source);
        assertTrue(unit.getTypes().stream().anyMatch(type -> type.getNameAsString().equals("Item")));
        assertTrue(unit.getTypes().stream().anyMatch(type -> type.getNameAsString().equals("Choices")));
    }

    @Test
    void invalidSourceStillFailsClosed() throws Exception {
        // 无效源码不得被当作成功解析，导入优化维持原有保守回退。
        String invalid = "package sample; class Broken { void method( }";
        Path source = directory.resolve("sample/Broken.java");
        Files.createDirectories(source.getParent());
        Files.writeString(source, invalid);
        assertThrows(Exception.class, () -> ServiceModelCodeGenerator.parseSrcFile(directory.toFile()));
        assertEquals(invalid, ImportOptimizer.optimizeImports("Broken.java", invalid));
    }
}
