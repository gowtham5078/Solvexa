package com.veriledger;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class VeriLedgerApplication {

    public static void main(String[] args) {
        SpringApplication.run(VeriLedgerApplication.class, args);
    }
}
