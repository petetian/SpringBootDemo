package com.pt.springdemo;

import com.pt.springdemo.entity.Subscription;
import com.pt.springdemo.repo.SubscriptionRepo;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SubscriptionService {

	private final SubscriptionRepo subscriptionRepo;

	public SubscriptionService(SubscriptionRepo subscriptionRepo) {
		this.subscriptionRepo = subscriptionRepo;
	}

	@Transactional(readOnly = true)
	public Subscription findBySubscriptionId(String subscriptionId) {
		return subscriptionRepo.findBySubscriptionId(subscriptionId);
	}

}
