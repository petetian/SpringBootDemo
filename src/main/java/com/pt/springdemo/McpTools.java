package com.pt.springdemo;

import java.time.LocalDateTime;
import java.util.List;

import com.pt.springdemo.entity.Customer;
import com.pt.springdemo.entity.Subscription;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "spring.ai.mcp.server.enabled", havingValue = "true")
public class McpTools {

	private static final Logger logger = LoggerFactory.getLogger(McpTools.class);

	private final CustomerService customers;

	private final SubscriptionService subscriptions;

	public McpTools(CustomerService customers, SubscriptionService subscriptions) {
		this.customers = customers;
		this.subscriptions = subscriptions;
	}

	@McpTool(name = "list_customers",
			description = "Read customers ordered by ID. Defaults to page 0 and size 20; maximum size 100.",
			generateOutputSchema = true,
			annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false))
	public CustomerPage listCustomers(
			@McpToolParam(description = "Zero-based page number; defaults to 0", required = false) Integer page,
			@McpToolParam(description = "Customers per page, from 1 to 100; defaults to 20",
					required = false) Integer size) {
		int pageNumber = page == null ? 0 : page;
		int pageSize = size == null ? 20 : size;
		if (pageNumber < 0 || pageSize < 1 || pageSize > 100) {
			throw new IllegalArgumentException("page must be nonnegative and size must be between 1 and 100.");
		}
		if ((long) pageNumber * pageSize > Integer.MAX_VALUE) {
			throw new IllegalArgumentException("page and size exceed the supported database offset.");
		}
		try {
			var result = customers.findPage(pageNumber, pageSize);
			return new CustomerPage(result.getContent().stream().map(CustomerView::from).toList(), pageNumber, pageSize,
					result.getTotalElements(), result.getTotalPages());
		}
		catch (DataAccessException ex) {
			logger.error("MCP customer query failed", ex);
			throw new IllegalStateException("Unable to read customers.");
		}
	}

	@McpTool(name = "get_subscription",
			description = "Read a subscription by its business subscriptionId, not its database ID.",
			generateOutputSchema = true,
			annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false))
	public SubscriptionView getSubscription(@McpToolParam(description = "Nonblank subscription business identifier",
			required = true) String subscriptionId) {
		if (subscriptionId == null || subscriptionId.isBlank()) {
			throw new IllegalArgumentException("subscriptionId must not be blank.");
		}
		try {
			Subscription subscription = subscriptions.findBySubscriptionId(subscriptionId);
			if (subscription == null) {
				throw new IllegalArgumentException("Subscription not found.");
			}
			return SubscriptionView.from(subscription);
		}
		catch (DataAccessException ex) {
			logger.error("MCP subscription query failed", ex);
			throw new IllegalStateException("Unable to read subscription.");
		}
	}

	public record CustomerPage(List<CustomerView> customers, int page, int size, long totalElements, int totalPages) {
	}

	public record CustomerView(Long id, String firstName, String lastName, String accountNumber,
			LocalDateTime createdAt, LocalDateTime updatedAt) {

		static CustomerView from(Customer customer) {
			return new CustomerView(customer.getId(), customer.getFirstName(), customer.getLastName(),
					customer.getAccountNumber(), customer.getCreatedAt(), customer.getUpdatedAt());
		}

	}

	public record SubscriptionView(Long id, String subscriptionId, String subscriptionName, String owner, String status,
			String email, LocalDateTime createdAt, LocalDateTime updatedAt) {

		static SubscriptionView from(Subscription subscription) {
			return new SubscriptionView(subscription.getId(), subscription.getSubscriptionId(),
					subscription.getSubscriptionName(), subscription.getOwner(), subscription.getStatus(),
					subscription.getEmail(), subscription.getCreatedAt(), subscription.getUpdatedAt());
		}

	}

}
