package com.pt.springdemo;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.test.annotation.DirtiesContext;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = { "spring.datasource.url=jdbc:h2:mem:mcp-disabled", "server.address=127.0.0.1" })
@DirtiesContext
class McpDisabledIntegrationTest {

	@LocalServerPort
	private int port;

	@Autowired
	private ApplicationContext context;

	@Test
	void defaultsToRestOnlyWithoutRegisteringMcpTools() throws Exception {
		assertTrue(context.getBeansOfType(McpTools.class).isEmpty());
		try (var http = HttpClient.newHttpClient()) {
			var health = http.send(
					HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/actuator/health")).GET().build(),
					HttpResponse.BodyHandlers.ofString());
			assertEquals(200, health.statusCode());
			var mcp = http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/mcp"))
				.header("Content-Type", "application/json")
				.header("Accept", "application/json, text/event-stream")
				.POST(HttpRequest.BodyPublishers.ofString("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\"}"))
				.build(), HttpResponse.BodyHandlers.ofString());
			assertEquals(404, mcp.statusCode());
		}
	}

}
