package com.amigoscode.s3;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;

@Configuration
public class S3Config {

    // @Value on @Bean method parameters instead of fields: no field injection
    @Bean
    public S3Client s3Client(@Value("${aws.region}") String awsRegion,
                             @Value("${aws.s3.mock}") boolean mock) {
        if (mock) {
            return new FakeS3();
        }
        // Builder pattern (AWS SDK v2)
        return S3Client.builder()
                .region(Region.of(awsRegion))
                .build();
    }

}
