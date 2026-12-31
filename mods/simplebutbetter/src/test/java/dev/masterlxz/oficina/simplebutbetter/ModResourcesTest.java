package dev.masterlxz.oficina.simplebutbetter;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ModResourcesTest {
	@Test
	void fabricModJsonUsesTheTargetFromGradleProperties() throws IOException {
		Properties props = gradleProperties();
		String json = resource("fabric.mod.json");

		assertFalse(json.contains("${"));
		assertTrue(json.contains("\"version\": \"" + props.getProperty("mod_version") + "\""));
		assertTrue(json.contains("\"fabricloader\": \">=" + props.getProperty("loader_version") + "\""));
		assertTrue(json.contains("\"minecraft\": \"~" + props.getProperty("minecraft_version") + "\""));
		assertTrue(json.contains("\"java\": \">=" + props.getProperty("java_version") + "\""));
	}

	@Test
	void mixinsUseTheTargetJavaLevelFromGradleProperties() throws IOException {
		Properties props = gradleProperties();
		String json = resource("simplebutbetter.mixins.json");

		assertFalse(json.contains("${"));
		assertTrue(json.contains("\"compatibilityLevel\": \"JAVA_" + props.getProperty("java_version") + "\""));
	}

	@Test
	void mixinsJsonListsClientAccessors() throws IOException {
		String json = resource("simplebutbetter.mixins.json");
		int clientStart = json.indexOf("\"client\"");
		int clientEnd = json.indexOf(']', clientStart);
		String clientBlock = json.substring(clientStart, clientEnd);

		assertTrue(clientBlock.contains("\"MerchantScreenAccessor\""), json);
		assertTrue(clientBlock.contains("\"ContainerScreenAccessor\""), json);
	}

	private static Properties gradleProperties() throws IOException {
		Properties props = new Properties();
		try (InputStream in = Files.newInputStream(Path.of("gradle.properties"))) {
			props.load(in);
		}
		return props;
	}

	private static String resource(String name) throws IOException {
		try (InputStream in = ModResourcesTest.class.getClassLoader().getResourceAsStream(name)) {
			assertNotNull(in, name);
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
	}
}
