package com.spendtrace;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class SpendtraceApplication {

	public static void main(String[] args) {
		SpringApplication.run(SpendtraceApplication.class, args);
	}

}
