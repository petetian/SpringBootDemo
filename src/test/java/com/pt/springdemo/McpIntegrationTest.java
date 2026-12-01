package com.pt.springdemo;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import com.pt.springdemo.entity.Customer;
import com.pt.springdemo.entity.Subscription;
import com.pt.springdemo.repo.CustomerRepo;
import com.pt.springdemo.repo.SubscriptionRepo;
import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport;
import io.modelcontextprotocol.spec.McpSchema;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.env.Environment;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = "spring.datasource.url=jdbc:h2:mem:mcp-enabled")
@ActiveProfiles("mcp-local")
@DirtiesContext
class McpIntegrationTest {

	@LocalServerPort
	private int port;

	@Autowired
	private CustomerRepo customers;

	@Autowired
	private SubscriptionRepo subscriptions;

	@Autowired
	private ObjectMapper mapper;

	@Autowired
	private Environment environment;

	private McpSyncClient client;

	private String subscriptionId;

	@BeforeEach
	void setUp() {
		customers.deleteAll();
		subscriptions.deleteAll();
		customers.saveAll(
				IntStream.range(0, 105).mapToObj(i -> new Customer("Customer" + i, "Test", "ACCOUNT" + i)).toList());
		subscriptionId = UUID.randomUUID().toString();
		subscriptions.save(new Subscription(subscriptionId, "Test plan", "Test owner", "active", "demo@example.test"));
		client = McpClient.sync(HttpClientStreamableHttpTransport.builder(baseUrl()).build())
			.requestTimeout(Duration.ofSeconds(10))
			.build();
		client.initialize();
	}

	@AfterEach
	void tearDown() {
		if (client != null) {
			client.closeGracefully();
		}
		subscriptions.deleteAll();
		customers.deleteAll();
	}

	@Test
	void discoversOnlyApprovedReadOnlyToolsOnLoopback() {
		assertEquals("127.0.0.1", environment.getProperty("server.address"));
		assertEquals("SpringBootDemo", client.getServerInfo().name());
		assertNull(client.getServerCapabilities().resources());
		assertNull(client.getServerCapabilities().prompts());
		assertNull(client.getServerCapabilities().completions());
		var tools = client.listTools().tools();
		assertEquals(Set.of("list_customers", "get_subscription"),
				tools.stream().map(McpSchema.Tool::name).collect(Collectors.toSet()));
		assertEquals(2, tools.size());
		for (var tool : tools) {
			assertEquals(Boolean.TRUE, tool.annotations().readOnlyHint());
			assertEquals(Boolean.FALSE, tool.annotations().destructiveHint());
			assertNotNull(tool.outputSchema());
		}
		var listTool = tools.stream().filter(tool -> tool.name().equals("list_customers")).findFirst().orElseThrow();
		var listSchema = mapper.valueToTree(listTool.inputSchema());
		assertTrue(listSchema.path("properties").has("page"));
		assertTrue(listSchema.path("properties").has("size"));
		assertFalse(listSchema.path("required").toString().contains("\"page\""));
		assertFalse(listSchema.path("required").toString().contains("\"size\""));
		var lookupTool = tools.stream()
			.filter(tool -> tool.name().equals("get_subscription"))
			.findFirst()
			.orElseThrow();
		assertTrue(mapper.valueToTree(lookupTool.inputSchema())
			.path("required")
			.toString()
			.contains("\"subscriptionId\""));

		var subscription = success("get_subscription", Map.of("subscriptionId", subscriptionId));
		assertEquals(subscriptionId, subscription.path("subscriptionId").asString());
		assertEquals("Test plan", subscription.path("subscriptionName").asString());
		assertEquals("Test owner", subscription.path("owner").asString());
		assertEquals("active", subscription.path("status").asString());
		assertEquals("demo@example.test", subscription.path("email").asString());
		assertTrue(subscription.path("id").asLong() > 0);
		assertTrue(subscription.path("createdAt").isString());
		assertTrue(subscription.path("updatedAt").isString());
		assertEquals(8, subscription.size());
	}

	@Test
	void paginatesAtDatabaseWithDefaultsMaximumAndStableOrdering() {
		var first = success("list_customers", Map.of());
		assertEquals(20, first.path("customers").size());
		assertEquals(0, first.path("page").asInt());
		assertEquals(20, first.path("size").asInt());
		assertEquals(105, first.path("totalElements").asLong());
		assertEquals(6, first.path("totalPages").asInt());
		assertEquals(5, first.size());
		assertEquals(6, first.path("customers").get(0).size());
		assertTrue(first.path("customers").get(0).path("createdAt").isString());
		var second = success("list_customers", Map.of("page", 1));
		assertTrue(first.path("customers").get(19).path("id").asLong() < second.path("customers")
			.get(0)
			.path("id")
			.asLong());
		var maximum = success("list_customers", Map.of("size", 100));
		assertEquals(100, maximum.path("customers").size());
		assertEquals(2, maximum.path("totalPages").asInt());
		List<Long> ids = new ArrayList<>();
		maximum.path("customers").forEach(customer -> ids.add(customer.path("id").asLong()));
		assertEquals(ids.stream().sorted().toList(), ids);
		var last = success("list_customers", Map.of("page", 1, "size", 100));
		assertEquals(5, last.path("customers").size());
		assertTrue(ids.getLast() < last.path("customers").get(0).path("id").asLong());
		assertEquals(0, success("list_customers", Map.of("page", 100)).path("customers").size());
	}

	@Test
	void returnsEmptyPageWhenNoCustomersExist() {
		customers.deleteAll();

		var result = success("list_customers", Map.of());

		assertTrue(result.path("customers").isArray());
		assertEquals(0, result.path("customers").size());
		assertEquals(0, result.path("page").asInt());
		assertEquals(20, result.path("size").asInt());
		assertEquals(0, result.path("totalElements").asLong());
		assertEquals(0, result.path("totalPages").asInt());
		assertEquals(0, customers.count());
	}

	@Test
	void supportsSingleCustomerPagesWithoutSkippingOrRepeatingRows() {
		var first = success("list_customers", Map.of("size", 1));
		var second = success("list_customers", Map.of("page", 1, "size", 1));
		var last = success("list_customers", Map.of("page", 104, "size", 1));
		var beyondLast = success("list_customers", Map.of("page", 105, "size", 1));

		assertEquals(1, first.path("customers").size());
		assertEquals(1, second.path("customers").size());
		assertEquals(1, last.path("customers").size());
		assertEquals(1, first.path("size").asInt());
		assertEquals(105, first.path("totalPages").asInt());
		assertEquals("Customer0", first.path("customers").get(0).path("firstName").asString());
		assertEquals("Customer1", second.path("customers").get(0).path("firstName").asString());
		assertEquals("Customer104", last.path("customers").get(0).path("firstName").asString());
		assertEquals(104, last.path("page").asInt());
		assertEquals(0, beyondLast.path("customers").size());
		assertEquals(105, beyondLast.path("totalElements").asLong());
	}

	@Test
	void rejectsArgumentsThatDoNotMatchPublishedToolSchemas() {
		assertToolError("list_customers", Map.of("page", "1"));
		assertToolError("list_customers", Map.of("size", 1.5));
		assertToolError("get_subscription", Map.of("subscriptionId", 123));
		assertEquals(105, customers.count());
		assertEquals(1, subscriptions.count());
		assertEquals(subscriptionId,
				success("get_subscription", Map.of("subscriptionId", subscriptionId)).path("subscriptionId")
					.asString());
	}

	@Test
	void hidesDatabaseFailureDetailsAndRecoversAfterDataIsCorrected() {
		var duplicate = subscriptions
			.save(new Subscription(subscriptionId, "Duplicate", "Other owner", "active", "other@example.test"));

		var result = client
			.callTool(new McpSchema.CallToolRequest("get_subscription", Map.of("subscriptionId", subscriptionId)));

		assertEquals(Boolean.TRUE, result.isError());
		assertNull(result.structuredContent());
		var message = assertInstanceOf(McpSchema.TextContent.class, result.content().getFirst()).text();
		assertTrue(message.contains("Unable to read subscription."));
		assertFalse(message.contains(subscriptionId));
		assertFalse(message.contains("other@example.test"));
		assertFalse(message.contains("IncorrectResultSize"));
		assertFalse(message.contains("select "));
		assertFalse(message.contains("jdbc:"));
		assertEquals(2, subscriptions.count());

		subscriptions.delete(duplicate);
		assertEquals("Test plan",
				success("get_subscription", Map.of("subscriptionId", subscriptionId)).path("subscriptionName")
					.asString());
	}

	@Test
	void reportsInvalidArgumentsAndMissingSubscriptionsAsToolErrors() {
		for (var arguments : List.of(Map.<String, Object>of("page", -1), Map.<String, Object>of("size", 0),
				Map.<String, Object>of("size", 101), Map.<String, Object>of("page", Integer.MAX_VALUE, "size", 100))) {
			assertToolError("list_customers", arguments);
		}
		assertToolError("get_subscription", Map.of("subscriptionId", "missing"));
		assertToolError("get_subscription", Map.of("subscriptionId", " "));
		assertToolError("get_subscription", Map.of());
		assertEquals(105, customers.count());
		assertEquals(1, subscriptions.count());
	}

	@Test
	void preservesRestEndpointsAndReadsRestCreatedCustomersThroughMcp() throws Exception {
		try (var http = HttpClient.newHttpClient()) {
			assertEquals("Spring boot is running!", get(http, "/"));
			assertEquals("Hello from Spring Boot", get(http, "/greeting"));
			assertEquals("UP", mapper.readTree(get(http, "/actuator/health")).path("status").asString());
			var before = mapper.readTree(get(http, "/customers"));
			assertTrue(before.isArray());
			assertEquals(105, before.size());
			var response = http.send(HttpRequest.newBuilder(URI.create(baseUrl() + "/create"))
				.header("Content-Type", "application/json")
				.POST(HttpRequest.BodyPublishers
					.ofString("{\"firstName\":\"Alice\",\"lastName\":\"Walker\",\"accountNumber\":\"REST-NEW\"}"))
				.build(), HttpResponse.BodyHandlers.ofString());
			assertEquals(200, response.statusCode());
			assertEquals("REST-NEW", mapper.readTree(response.body()).path("accountNumber").asString());
			assertEquals(106, mapper.readTree(get(http, "/customers")).size());
			var page = success("list_customers", Map.of("page", 1, "size", 100));
			assertEquals(106, page.path("totalElements").asLong());
			assertEquals("REST-NEW", page.path("customers").get(5).path("accountNumber").asString());
		}
	}

	@Test
	@EnabledOnOs(OS.WINDOWS)
	void runsPowerShellSmokeTestsAgainstLiveMcpServer(@TempDir Path tempDirectory) throws Exception {
		Path output = tempDirectory.resolve("powershell-smoke.log");
		for (var scenario : List.of(Map.entry(subscriptionId, 0), Map.entry("", 0),
				Map.entry("missing-" + UUID.randomUUID(), 1))) {
			var command = new ArrayList<>(List.of("powershell.exe", "-NoProfile", "-ExecutionPolicy", "RemoteSigned",
					"-File", Path.of("test.ps1").toAbsolutePath().toString(), "-BaseUrl", baseUrl()));
			if (!scenario.getKey().isEmpty()) {
				command.addAll(List.of("-SubscriptionId", scenario.getKey()));
			}
			var process = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(output.toFile()).start();
			try {
				assertTrue(process.waitFor(90, TimeUnit.SECONDS), "PowerShell smoke tests timed out.");
				String transcript = Files.readString(output);
				assertEquals(scenario.getValue().intValue(), process.exitValue(), transcript);
				assertTrue(transcript.contains("MCP session closed."), transcript);
				if (scenario.getValue() == 0) {
					assertTrue(transcript.contains("PASS: Customers retrieved through MCP."), transcript);
				}
				if (scenario.getKey().isEmpty()) {
					assertTrue(transcript.contains("[12] SKIP:"), transcript);
				}
				else if (scenario.getValue() == 1) {
					assertTrue(transcript.contains("Subscription not found."), transcript);
				}
				else {
					assertTrue(transcript.contains("PASS: Existing subscription returned."), transcript);
				}
			}
			finally {
				if (process.isAlive()) {
					process.destroyForcibly();
				}
			}
		}
	}

	private String get(HttpClient http, String path) throws Exception {
		var response = http.send(HttpRequest.newBuilder(URI.create(baseUrl() + path)).GET().build(),
				HttpResponse.BodyHandlers.ofString());
		assertEquals(200, response.statusCode());
		return response.body();
	}

	private JsonNode success(String name, Map<String, Object> arguments) {
		var result = client.callTool(new McpSchema.CallToolRequest(name, arguments));
		assertFalse(Boolean.TRUE.equals(result.isError()), () -> result.content().toString());
		assertNotNull(result.structuredContent());
		JsonNode structured = mapper.valueToTree(result.structuredContent());
		var text = assertInstanceOf(McpSchema.TextContent.class, result.content().getFirst());
		assertEquals(structured, mapper.readTree(text.text()));
		return structured;
	}

	private void assertToolError(String name, Map<String, Object> arguments) {
		var result = client.callTool(new McpSchema.CallToolRequest(name, arguments));
		assertEquals(Boolean.TRUE, result.isError());
		assertFalse(result.content().isEmpty());
	}

	private String baseUrl() {
		return "http://127.0.0.1:" + port;
	}

}
