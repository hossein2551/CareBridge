package se.carebridge.openapi;

import java.util.List;

import org.eclipse.microprofile.openapi.OASFilter;
import org.eclipse.microprofile.openapi.models.Operation;

public class PublicOperationSecurityFilter implements OASFilter {

    @Override
    public Operation filterOperation(Operation operation) {
        String id = operation.getOperationId();

        if ("FhirResource.metadata".equals(id)
                || "GreetingResource.hello".equals(id)) {
            operation.setSecurity(List.of());
        }

        return operation;
    }
}