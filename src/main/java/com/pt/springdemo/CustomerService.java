package com.pt.springdemo;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import org.springframework.stereotype.Service;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.transaction.annotation.Transactional;

import com.pt.springdemo.entity.Customer;
import com.pt.springdemo.repo.CustomerRepo;

@Service
public class CustomerService {

	private final CustomerRepo customerRepo;

	public CustomerService(CustomerRepo customerRepo) {
		this.customerRepo = customerRepo;
	}

	public List<Customer> findAll() {
		return customerRepo.findAll();
	}

	@Transactional(readOnly = true)
	public Page<Customer> findPage(int page, int size) {
		return customerRepo.findAll(PageRequest.of(page, size, Sort.by(Customer::getId)));
	}

	public Customer save(Customer customer) {
		AtomicReference<Customer> newCustomer = new AtomicReference<>(customerRepo.save(customer));
		return newCustomer.get();
	}

}
