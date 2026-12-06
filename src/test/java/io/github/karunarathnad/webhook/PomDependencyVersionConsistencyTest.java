package io.github.karunarathnad.webhook;

import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.File;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Guards against the example app silently drifting back onto a vulnerable transitive
 * dependency version: {@code example/pom.xml} overrides {@code httpclient5}, {@code httpcore5},
 * {@code jackson-bom}, and {@code logback} to the same patched versions the root {@code pom.xml}
 * pins for the library itself (see SECURITY.md), and the two must be bumped together.
 */
class PomDependencyVersionConsistencyTest {

    private static final List<String> SHARED_VERSION_PROPERTIES =
            List.of("httpclient5.version", "httpcore5.version", "jackson-bom.version", "logback.version");

    @Test
    void exampleAppPinsTheSamePatchedDependencyVersionsAsTheRootProject() throws Exception {
        File repoRoot = findRepoRoot(new File(System.getProperty("user.dir")));
        Map<String, String> rootProperties = readPomProperties(new File(repoRoot, "pom.xml"));
        Map<String, String> exampleProperties = readPomProperties(new File(repoRoot, "example/pom.xml"));

        for (String property : SHARED_VERSION_PROPERTIES) {
            assertThat(exampleProperties)
                    .as("example/pom.xml property <%s>", property)
                    .containsKey(property);
            assertThat(exampleProperties.get(property))
                    .as("example/pom.xml <%s> must match the version pinned in the root pom.xml", property)
                    .isEqualTo(rootProperties.get(property));
        }
    }

    private static File findRepoRoot(File start) {
        for (File dir = start; dir != null; dir = dir.getParentFile()) {
            if (new File(dir, "pom.xml").isFile() && new File(dir, "example/pom.xml").isFile()) {
                return dir;
            }
        }
        throw new IllegalStateException("Could not locate repo root (expected pom.xml and example/pom.xml) from " + start);
    }

    private static Map<String, String> readPomProperties(File pomFile) throws Exception {
        Document document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(pomFile);
        NodeList projectChildren = document.getDocumentElement().getChildNodes();
        Map<String, String> properties = new HashMap<>();
        for (int i = 0; i < projectChildren.getLength(); i++) {
            if (projectChildren.item(i) instanceof Element element && "properties".equals(element.getTagName())) {
                NodeList propertyNodes = element.getChildNodes();
                for (int j = 0; j < propertyNodes.getLength(); j++) {
                    if (propertyNodes.item(j) instanceof Element property) {
                        properties.put(property.getTagName(), property.getTextContent().trim());
                    }
                }
            }
        }
        return properties;
    }
}
