FROM mcr.microsoft.com/dotnet/sdk:11.0.101 AS build

WORKDIR /src

COPY src/CareBridge.Integration.Domain/*.csproj src/CareBridge.Integration.Domain/
COPY src/CareBridge.Integration.Application/*.csproj src/CareBridge.Integration.Application/
COPY src/CareBridge.Integration.Infrastructure/*.csproj src/CareBridge.Integration.Infrastructure/
COPY src/CareBridge.Integration.Api/*.csproj src/CareBridge.Integration.Api/

RUN dotnet restore src/CareBridge.Integration.Api/CareBridge.Integration.Api.csproj

COPY src/ src/

RUN dotnet publish src/CareBridge.Integration.Api/CareBridge.Integration.Api.csproj \
    --configuration Release \
    --no-restore \
    --output /app/publish \
    /p:UseAppHost=false

FROM mcr.microsoft.com/dotnet/aspnet:10.0.16 AS runtime

WORKDIR /app

COPY --from=build /app/publish .

ENV ASPNETCORE_HTTP_PORTS=8083
ENV ASPNETCORE_ENVIRONMENT=Production

EXPOSE 8083
EXPOSE 9103

USER $APP_UID

ENTRYPOINT ["dotnet", "CareBridge.Integration.Api.dll"]
