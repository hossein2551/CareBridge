using CareBridge.Integration.Application.Contracts;
using CareBridge.Integration.Application.Interfaces;
using CareBridge.Integration.Domain.Entities;
using CareBridge.Integration.Domain.Enums;
using Microsoft.EntityFrameworkCore;
using System.Linq.Expressions;

namespace CareBridge.Integration.Infrastructure.Persistence;

public sealed class IntegrationEventReader(
    IntegrationDbContext db) : IIntegrationEventReader
{
    private static readonly Expression<
        Func<IntegrationEvent, IntegrationEventResponse>> Projection =
        e => new IntegrationEventResponse(
            e.EventId,
            e.EventType,
            e.SourceService,
            e.Status.ToString(),
            e.ReceivedAt,
            e.ProcessedAt);

    public async Task<IntegrationEventPage> SearchAsync(
        int offset,
        int limit,
        IntegrationStatus? status,
        CancellationToken ct)
    {
        var query = db.IntegrationEvents.AsNoTracking();

        if (status.HasValue)
            query = query.Where(e => e.Status == status.Value);

        var total = await query.CountAsync(ct);

        var items = await query
            .OrderByDescending(e => e.ReceivedAt)
            .ThenBy(e => e.EventId)
            .Skip(offset)
            .Take(limit)
            .Select(Projection)
            .ToListAsync(ct);

        return new IntegrationEventPage(
            items, offset, limit, total);
    }

    public Task<IntegrationEventResponse?> FindAsync(
        Guid eventId,
        CancellationToken ct)
    {
        return db.IntegrationEvents
            .AsNoTracking()
            .Where(e => e.EventId == eventId)
            .Select(Projection)
            .SingleOrDefaultAsync(ct);
    }

    public async Task<IntegrationSummary> GetSummaryAsync(
        CancellationToken ct)
    {
        var counts = await db.IntegrationEvents
            .AsNoTracking()
            .GroupBy(e => e.Status)
            .Select(g => new
            {
                Status = g.Key,
                Count = g.Count()
            })
            .ToDictionaryAsync(
                x => x.Status, x => x.Count, ct);

        return new IntegrationSummary(
            counts.Values.Sum(),
            counts.GetValueOrDefault(IntegrationStatus.Pending),
            counts.GetValueOrDefault(IntegrationStatus.Processed),
            counts.GetValueOrDefault(IntegrationStatus.Failed));
    }
}
