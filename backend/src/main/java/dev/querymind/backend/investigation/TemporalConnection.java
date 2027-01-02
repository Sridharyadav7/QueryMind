package dev.querymind.backend.investigation;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.querymind.backend.BackendProperties;
import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowClientOptions;
import io.temporal.common.converter.DataConverter;
import io.temporal.common.converter.DefaultDataConverter;
import io.temporal.common.converter.JacksonJsonPayloadConverter;
import io.temporal.serviceclient.WorkflowServiceStubs;
import io.temporal.serviceclient.WorkflowServiceStubsOptions;
import io.temporal.worker.Worker;
import io.temporal.worker.WorkerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Connects to Temporal and offers to run investigations. */
@Configuration
class TemporalConnection {

    @Bean(destroyMethod = "shutdownNow")
    WorkflowServiceStubs temporalService(BackendProperties properties) {
        return WorkflowServiceStubs.newServiceStubs(
                WorkflowServiceStubsOptions.newBuilder().setTarget(properties.temporal()).build());
    }

    @Bean
    WorkflowClient temporalClient(WorkflowServiceStubs service) {
        return WorkflowClient.newInstance(service,
                WorkflowClientOptions.newBuilder().setDataConverter(dataConverter()).build());
    }

    @Bean(initMethod = "start", destroyMethod = "shutdown")
    WorkerFactory temporalWorkers(WorkflowClient client, DataActivities data) {
        WorkerFactory factory = WorkerFactory.newInstance(client);
        Worker worker = factory.newWorker(InvestigationWorkflow.TASK_QUEUE);
        worker.registerWorkflowImplementationTypes(InvestigationWorkflowImpl.class);
        worker.registerActivitiesImplementations(data);
        return factory;
    }

    /** Reads money as exact decimals. The usual kind of decimal number can be off by a little. */
    static DataConverter dataConverter() {
        ObjectMapper json = JacksonJsonPayloadConverter.newDefaultObjectMapper()
                .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
        return DefaultDataConverter.newDefaultInstance()
                .withPayloadConverterOverrides(new JacksonJsonPayloadConverter(json));
    }
}
