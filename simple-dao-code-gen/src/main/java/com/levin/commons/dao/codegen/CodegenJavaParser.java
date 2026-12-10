package com.levin.commons.dao.codegen;

import com.github.javaparser.JavaParser;
import com.github.javaparser.ParseProblemException;
import com.github.javaparser.ParseResult;
import com.github.javaparser.ParserConfiguration;
import com.github.javaparser.ast.CompilationUnit;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.file.Path;

/** 生成器专用解析器，避免修改宿主进程的静态解析配置。 */
final class CodegenJavaParser {
    private CodegenJavaParser() { }

    private static JavaParser parser() {
        // 每次创建独立实例，兼容并发调用及宿主自定义的语言级别。
        return new JavaParser(new ParserConfiguration().setLanguageLevel(ParserConfiguration.LanguageLevel.JAVA_17));
    }

    private static CompilationUnit require(ParseResult<CompilationUnit> result) {
        if (!result.isSuccessful() || result.getResult().isEmpty()) {
            throw new ParseProblemException(result.getProblems());
        }
        return result.getResult().orElseThrow();
    }

    static CompilationUnit parse(String source) {
        return require(parser().parse(source));
    }

    static CompilationUnit parse(File source) throws FileNotFoundException {
        return require(parser().parse(source));
    }

    static CompilationUnit parse(Path source) throws IOException {
        return require(parser().parse(source));
    }
}
