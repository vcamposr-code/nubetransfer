package cl.utem.nubetransfer.transferencias.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.SqsClientBuilder;

import java.net.URI;

/**
 * Cliente SQS (AWS SDK v2). Solo se crea si SQS_QUEUE_URL tiene valor.
 * En AWS: credenciales del ROL de la EC2 (cadena por defecto del SDK). Nunca access keys.
 * En local: SQS_ENDPOINT apunta a ElasticMQ, que acepta credenciales ficticias.
 */
@Configuration
@ConditionalOnExpression("!'${sqs.queue-url:}'.isEmpty()")
public class SqsConfig {
    private static final Logger log = LoggerFactory.getLogger(SqsConfig.class);

    @Bean(destroyMethod = "close")
    public SqsClient sqsClient(@Value("${sqs.region}") String region, @Value("${sqs.endpoint:}") String endpoint) {
        SqsClientBuilder b = SqsClient.builder().region(Region.of(region));
        if (!endpoint.isEmpty()) {
            log.info("SQS local en {}", endpoint);
            b.endpointOverride(URI.create(endpoint))
             .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create("local", "local")));
        } else {
            b.credentialsProvider(DefaultCredentialsProvider.create());
        }
        return b.build();
    }
}
