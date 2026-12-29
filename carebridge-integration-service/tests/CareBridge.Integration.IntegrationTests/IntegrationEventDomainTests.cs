using CareBridge.Integration.Domain.Entities;
using CareBridge.Integration.Domain.Enums;
using Xunit;

namespace CareBridge.Integration.IntegrationTests;

public sealed class IntegrationEventDomainTests
{
    private static IntegrationEvent CreateEvent() =>
        new(
            Guid.NewGuid(),
            "AppointmentCreated",
            "carebridge-api",
            "{}");

    [Fact]
    public void NewEvent_HasPendingStatus()
    {
        var item = CreateEvent();

        Assert.Equal(IntegrationStatus.Pending, item.Status);
        Assert.NotEqual(Guid.Empty, item.Id);
        Assert.NotEqual(Guid.Empty, item.EventId);
        Assert.Null(item.ProcessedAt);
        Assert.Null(item.TransformedPayload);
        Assert.Null(item.ErrorMessage);
    }

    [Fact]
    public void NewEvent_RejectsEmptyEventId()
    {
        Assert.ThrowsAny<ArgumentException>(() =>
            new IntegrationEvent(
                Guid.Empty,
                "AppointmentCreated",
                "carebridge-api",
                "{}"));
    }

    [Theory]
    [InlineData("")]
    [InlineData(" ")]
    public void NewEvent_RejectsEmptyEventType(string value)
    {
        Assert.ThrowsAny<ArgumentException>(() =>
            new IntegrationEvent(
                Guid.NewGuid(),
                value,
                "carebridge-api",
                "{}"));
    }

    [Theory]
    [InlineData("")]
    [InlineData(" ")]
    public void NewEvent_RejectsEmptySource(string value)
    {
        Assert.ThrowsAny<ArgumentException>(() =>
            new IntegrationEvent(
                Guid.NewGuid(),
                "AppointmentCreated",
                value,
                "{}"));
    }

    [Theory]
    [InlineData("")]
    [InlineData(" ")]
    public void NewEvent_RejectsEmptyPayload(string value)
    {
        Assert.ThrowsAny<ArgumentException>(() =>
            new IntegrationEvent(
                Guid.NewGuid(),
                "AppointmentCreated",
                "carebridge-api",
                value));
    }

    [Fact]
    public void MarkProcessed_UpdatesState()
    {
        var item = CreateEvent();

        item.MarkProcessed("{\"status\":\"booked\"}");

        Assert.Equal(IntegrationStatus.Processed, item.Status);
        Assert.NotNull(item.ProcessedAt);
        Assert.NotNull(item.TransformedPayload);
        Assert.Null(item.ErrorMessage);
    }

    [Fact]
    public void MarkFailed_UpdatesState()
    {
        var item = CreateEvent();

        item.MarkFailed("Controlled failure");

        Assert.Equal(IntegrationStatus.Failed, item.Status);
        Assert.Equal("Controlled failure", item.ErrorMessage);
        Assert.Null(item.TransformedPayload);
    }

    [Fact]
    public void ProcessedEvent_CannotBeProcessedAgain()
    {
        var item = CreateEvent();
        item.MarkProcessed("{}");

        Assert.Throws<InvalidOperationException>(
            () => item.MarkProcessed("{}"));
    }

    [Fact]
    public void ProcessedEvent_CannotBecomeFailed()
    {
        var item = CreateEvent();
        item.MarkProcessed("{}");

        Assert.Throws<InvalidOperationException>(
            () => item.MarkFailed("Failure"));
    }

    [Fact]
    public void FailedEvent_CannotBecomeProcessed()
    {
        var item = CreateEvent();
        item.MarkFailed("Failure");

        Assert.Throws<InvalidOperationException>(
            () => item.MarkProcessed("{}"));
    }

    [Fact]
    public void FailedEvent_CannotFailAgain()
    {
        var item = CreateEvent();
        item.MarkFailed("Failure");

        Assert.Throws<InvalidOperationException>(
            () => item.MarkFailed("Another failure"));
    }

    [Fact]
    public void MarkProcessed_RejectsEmptyPayload()
    {
        var item = CreateEvent();

        Assert.ThrowsAny<ArgumentException>(
            () => item.MarkProcessed(""));

        Assert.Equal(IntegrationStatus.Pending, item.Status);
    }

    [Fact]
    public void MarkFailed_RejectsEmptyError()
    {
        var item = CreateEvent();

        Assert.ThrowsAny<ArgumentException>(
            () => item.MarkFailed(""));

        Assert.Equal(IntegrationStatus.Pending, item.Status);
    }
}
