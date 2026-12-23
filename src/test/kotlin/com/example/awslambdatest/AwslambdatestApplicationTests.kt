package com.example.awslambdatest

import com.iotabuild.campuscircle.CampuscircleApplication
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import org.springframework.boot.test.context.SpringBootTest

@SpringBootTest(classes = [CampuscircleApplication::class])
@EnabledIfEnvironmentVariable(named = "SPRING_CONTEXT_TEST", matches = "true")
class AwslambdatestApplicationTests {

	@Test
	fun contextLoads() {
	}

}
