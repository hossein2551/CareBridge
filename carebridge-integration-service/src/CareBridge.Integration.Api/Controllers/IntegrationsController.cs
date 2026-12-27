using Microsoft.AspNetCore.Authorization;
using CareBridge.Integration.Application.Contracts;
using CareBridge.Integration.Application.Interfaces;
using CareBridge.Integration.Domain.Enums;
using Microsoft.AspNetCore.Mvc;

namespace CareBridge.Integration.Api.Controllers;

[Authorize(Policy = "IntegrationAdmin")]
[ApiController]
[Route("api/integrations")]
public sealed class IntegrationsController(
    IIntegrationEventReader reader) : ControllerBase
{
    [HttpGet]
    [ProducesResponseType<IntegrationEventPage>(200)]
    [ProducesResponseType<ProblemDetails>(400)]
    public async Task<ActionResult<IntegrationEventPage>> Search(
        CancellationToken ct,
        [FromQuery] int offset = 0,
        [FromQuery] int limit = 20,
        [FromQuery] IntegrationStatus? status = null)
    {
        if (offset < 0 || limit < 1 || limit > 100)
        {
            return Problem(
                statusCode: 400,
                title: "Invalid pagination",
                detail: "Offset must be non-negative and limit must be between 1 and 100.");
        }

        if (status.HasValue &&
            !Enum.IsDefined(status.Value))
        {
            return Problem(
                statusCode: 400,
                title: "Invalid integration status");
        }

        return Ok(await reader.SearchAsync(
            offset, limit, status, ct));
    }

    [HttpGet("{eventId:guid}")]
    [ProducesResponseType<IntegrationEventResponse>(200)]
    [ProducesResponseType(404)]
    public async Task<ActionResult<IntegrationEventResponse>> Get(
        Guid eventId,
        CancellationToken ct)
    {
        var result = await reader.FindAsync(eventId, ct);

        if (result is null)
            return NotFound();

        return Ok(result);
    }

    [HttpGet("summary")]
    [ProducesResponseType<IntegrationSummary>(200)]
    public async Task<ActionResult<IntegrationSummary>> Summary(
        CancellationToken ct)
    {
        return Ok(await reader.GetSummaryAsync(ct));
    }
}
