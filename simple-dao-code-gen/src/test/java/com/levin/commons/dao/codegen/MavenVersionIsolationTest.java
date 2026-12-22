package com.levin.commons.dao.codegen;

import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.xpath.XPathFactory;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** 保护 6.0 的 Maven 坐标，避免同名快照覆盖旧分支。 */
class MavenVersionIsolationTest {
    private static final String VERSION = "6.0.0-SNAPSHOT";
    private static final Path ROOT = Files.isDirectory(Path.of("simple-dao-code-gen"))
            ? Path.of("") : Path.of("..");

    private static Document pom(String file) throws Exception {
        var factory = DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        return factory.newDocumentBuilder().parse(ROOT.resolve(file).toFile());
    }

    @Test
    void allDaoModulesUseRootRevision() throws Exception {
        var project = pom("pom.xml");
        var xpath = XPathFactory.newInstance().newXPath();
        assertEquals(VERSION, xpath.evaluate("/project/properties/revision", project), "pom.xml");
        assertEquals("${revision}", xpath.evaluate("/project/version", project));
        var modules = project.getElementsByTagName("module");
        assertTrue(modules.getLength() > 0);
        for (int i = 0; i < modules.getLength(); i++) {
            String module = modules.item(i).getTextContent().trim();
            if (module.equals("simple-dao-code-gen-example")) continue;
            var model = pom(module + "/pom.xml");
            assertEquals("${revision}", xpath.evaluate("/project/parent/version", model), module);
            assertTrue(xpath.evaluate("/project/version", model).isEmpty(), module + " 应继承父版本");
            assertTrue(xpath.evaluate("/project/properties/revision", model).isEmpty(), module);
            var dependencies = model.getElementsByTagName("dependency");
            for (int j = 0; j < dependencies.getLength(); j++) {
                var dep = (Element) dependencies.item(j);
                String artifact = dep.getElementsByTagName("artifactId").item(0).getTextContent();
                if (artifact.startsWith("simple-dao-")) {
                    assertEquals("${project.version}", dep.getElementsByTagName("version").item(0).getTextContent(),
                            module + " -> " + artifact);
                }
            }
        }
    }

    @Test
    void templateAndConsumerExamplesUseThisBranch() throws Exception {
        var template = pom("simple-dao-code-gen/template/pom.xml");
        var xpath = XPathFactory.newInstance().newXPath();
        assertEquals(VERSION, xpath.evaluate("/project/properties/levin.simple-dao.version", template));
        assertEquals("${levin.simple-dao.version}",
                xpath.evaluate("//plugin[artifactId='simple-dao-codegen']/version", template));
        for (String file : new String[]{"README.md", "quickstart.md", "manual.md"}) {
            String text = Files.readString(ROOT.resolve(file));
            assertTrue(text.contains(VERSION), file);
            assertFalse(text.contains("4.3.0-SNAPSHOT"), file);
        }
    }
}
