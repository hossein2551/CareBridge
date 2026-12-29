using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.OpenApi;
using Microsoft.OpenApi;

namespace CareBridge.Integration.Api.Security;

public sealed class JwtOpenApiDocumentTransformer
    : IOpenApiDocumentTransformer
{
    public Task TransformAsync(
        OpenApiDocument document,
        OpenApiDocumentTransformerContext context,
        CancellationToken cancellationToken)
    {
        document.Components ??= new OpenApiComponents();

        document.Components.SecuritySchemes ??=
            new Dictionary<string, IOpenApiSecurityScheme>();

        document.Components.SecuritySchemes["Bearer"] =
            new OpenApiSecurityScheme
            {
                Type = SecuritySchemeType.Http,
                Scheme = "bearer",
                BearerFormat = "JWT",
                Description = "Keycloak access token"
            };

        foreach (var path in document.Paths)
        {
            if (!path.Key.StartsWith(
                "/api/integrations",
                StringComparison.Ordinal))
            {
                continue;
            }

            if (path.Value.Operations is null)
                continue;

            foreach (var operation in path.Value.Operations.Values)
            {
                operation.Security ??=
                    new List<OpenApiSecurityRequirement>();

                operation.Security.Add(
                    new OpenApiSecurityRequirement
                    {
                        [new OpenApiSecuritySchemeReference(
                            "Bearer", document)] = new List<string>()
                    });

                operation.Responses ??= new OpenApiResponses();

                operation.Responses["401"] =
                    new OpenApiResponse
                    {
                        Description = "Missing or invalid access token"
                    };

                operation.Responses["403"] =
                    new OpenApiResponse
                    {
                        Description = "ADMIN realm role required"
                    };
            }
        }

        return Task.CompletedTask;
    }
}
