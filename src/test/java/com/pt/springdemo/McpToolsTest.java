package com.pt.springdemo;

import java.util.List;

import com.pt.springdemo.entity.Customer;
import com.pt.springdemo.entity.Subscription;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class McpToolsTest {

	private final CustomerService customers = mock(CustomerService.class);

	private final SubscriptionService subscriptions = mock(SubscriptionService.class);

	private final McpTools tools = new McpTools(customers, subscriptions);

	@Test
	void defaultsToFirstPageOfTwentyCustomers() {
		when(customers.findPage(0, 20))
			.thenReturn(new PageImpl<>(List.of(new Customer("John", "Doe", "A100")), PageRequest.of(0, 20), 1));

		var result = tools.listCustomers(null, null);

		assertEquals(0, result.page());
		assertEquals(20, result.size());
		assertEquals(1, result.totalElements());
		assertEquals(1, result.totalPages());
		assertEquals("A100", result.customers().getFirst().accountNumber());
	}

	@Test
	void rejectsInvalidPaginationBeforeQuerying() {
		assertThrows(IllegalArgumentException.class, () -> tools.listCustomers(-1, 20));
		assertThrows(IllegalArgumentException.class, () -> tools.listCustomers(0, -1));
		assertThrows(IllegalArgumentException.class, () -> tools.listCustomers(0, 0));
		assertThrows(IllegalArgumentException.class, () -> tools.listCustomers(0, 101));
		assertThrows(IllegalArgumentException.class, () -> tools.listCustomers(Integer.MAX_VALUE, 100));
		verifyNoInteractions(customers);
	}

	@Test
	void rejectsMissingSubscriptionIdentifiersBeforeQuerying() {
		assertThrows(IllegalArgumentException.class, () -> tools.getSubscription(null));
		assertThrows(IllegalArgumentException.class, () -> tools.getSubscription(""));
		assertThrows(IllegalArgumentException.class, () -> tools.getSubscription("  "));
		assertThrows(IllegalArgumentException.class, () -> tools.getSubscription("\t\n"));
		verifyNoInteractions(subscriptions);
	}

	@Test
	void returnsSubscriptionByBusinessIdentifierAndReportsNotFound() {
		when(subscriptions.findBySubscriptionId("sub-1"))
			.thenReturn(new Subscription("sub-1", "Demo", "owner", "active", "demo@example.test"));

		var result = tools.getSubscription("sub-1");

		assertEquals("sub-1", result.subscriptionId());
		assertEquals("demo@example.test", result.email());
		assertThrows(IllegalArgumentException.class, () -> tools.getSubscription("missing"));
	}

	@Test
	void doesNotExposePersistenceErrorDetails() {
		when(customers.findPage(0, 20))
			.thenThrow(new DataAccessResourceFailureException("private database connection details"));
		when(subscriptions.findBySubscriptionId("sub-1"))
			.thenThrow(new DataAccessResourceFailureException("private database connection details"));

		assertEquals("Unable to read customers.",
				assertThrows(IllegalStateException.class, () -> tools.listCustomers(null, null)).getMessage());
		assertEquals("Unable to read subscription.",
				assertThrows(IllegalStateException.class, () -> tools.getSubscription("sub-1")).getMessage());
	}

}
