using CareBridge.Integration.Domain.Entities;
using Microsoft.EntityFrameworkCore;

namespace CareBridge.Integration.Infrastructure.Persistence;

public sealed class IntegrationDbContext(
    DbContextOptions<IntegrationDbContext> options)
    : DbContext(options)
{
    public DbSet<IntegrationEvent> IntegrationEvents =>
        Set<IntegrationEvent>();

    protected override void OnModelCreating(ModelBuilder modelBuilder)
    {
        var entity = modelBuilder.Entity<IntegrationEvent>();

        entity.ToTable("integration_events");

        entity.HasKey(x => x.Id);

        entity.HasIndex(x => x.EventId)
            .IsUnique()
            .HasDatabaseName("ux_integration_events_event_id");

        entity.HasIndex(x => x.ReceivedAt);
        entity.HasIndex(x => x.Status);

        entity.Property(x => x.EventType)
            .HasMaxLength(100)
            .IsRequired();

        entity.Property(x => x.SourceService)
            .HasMaxLength(100)
            .IsRequired();

        entity.Property(x => x.Payload)
            .HasColumnType("jsonb")
            .IsRequired();

        entity.Property(x => x.TransformedPayload)
            .HasColumnType("jsonb");

        entity.Property(x => x.Status)
            .HasConversion<string>()
            .HasMaxLength(20)
            .IsRequired();

        entity.Property(x => x.ErrorMessage)
            .HasMaxLength(1000);

        entity.Property(x => x.ReceivedAt)
            .IsRequired();
    }
}
