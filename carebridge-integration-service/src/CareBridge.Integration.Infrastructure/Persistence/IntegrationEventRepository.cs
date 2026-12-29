using CareBridge.Integration.Application.Interfaces;
using CareBridge.Integration.Domain.Entities;
using Microsoft.EntityFrameworkCore;
using Npgsql;

namespace CareBridge.Integration.Infrastructure.Persistence;

public sealed class IntegrationEventRepository(
    IntegrationDbContext dbContext)
    : IIntegrationEventRepository
{
    public Task<IntegrationEvent?> FindByEventIdAsync(
        Guid eventId,
        CancellationToken cancellationToken = default)
    {
        return dbContext.IntegrationEvents
            .AsNoTracking()
            .SingleOrDefaultAsync(
                x => x.EventId == eventId,
                cancellationToken);
    }

    public async Task<bool> TryAddAsync(
        IntegrationEvent integrationEvent,
        CancellationToken cancellationToken = default)
    {
        ArgumentNullException.ThrowIfNull(integrationEvent);

        dbContext.IntegrationEvents.Add(integrationEvent);

        try
        {
            await dbContext.SaveChangesAsync(cancellationToken);
            return true;
        }
        catch (DbUpdateException exception)
            when (exception.InnerException is PostgresException postgres
                && postgres.SqlState == PostgresErrorCodes.UniqueViolation
                && postgres.ConstraintName == "ux_integration_events_event_id")
        {
            dbContext.Entry(integrationEvent).State =
                EntityState.Detached;

            return false;
        }
    }
}
