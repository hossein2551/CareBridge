FROM postgres:17

USER root

RUN apt-get update \
    && apt-get install -y --no-install-recommends ca-certificates \
    && update-ca-certificates \
    && rm -rf /var/lib/apt/lists/*

COPY infrastructure/azure/postgresql/bootstrap.sql /opt/carebridge/bootstrap.sql
COPY infrastructure/azure/postgresql/bootstrap.sh /opt/carebridge/bootstrap.sh

RUN sed -i 's/\r$//' /opt/carebridge/bootstrap.sh \
    && chmod 755 /opt/carebridge/bootstrap.sh

USER postgres

ENTRYPOINT ["/opt/carebridge/bootstrap.sh"]
