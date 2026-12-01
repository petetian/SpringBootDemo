package com.pt.springdemo.repo;

import java.util.List;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.repository.CrudRepository;

import com.pt.springdemo.entity.Customer;

public interface CustomerRepo extends CrudRepository<Customer, Long> {

	List<Customer> findAll();

	Page<Customer> findAll(Pageable pageable);

}
