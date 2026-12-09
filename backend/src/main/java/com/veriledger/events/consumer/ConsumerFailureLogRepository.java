package com.veriledger.events.consumer;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface ConsumerFailureLogRepository extends JpaRepository<ConsumerFailureLog, UUID> {
}
