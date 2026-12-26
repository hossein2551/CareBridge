FROM rabbitmq:4.2.9-management

COPY infrastructure/rabbitmq/definitions.json /etc/rabbitmq/definitions.json
COPY infrastructure/rabbitmq/init.sh /opt/carebridge/init.sh
COPY infrastructure/rabbitmq/healthcheck.sh /opt/carebridge/healthcheck.sh
COPY infrastructure/azure/rabbitmq/start.sh /opt/carebridge/start.sh

RUN sed -i 's/\r$//' /opt/carebridge/*.sh \
    && chmod 755 /opt/carebridge/*.sh

HEALTHCHECK --interval=30s --timeout=60s --start-period=120s --retries=3 CMD gosu rabbitmq sh /opt/carebridge/healthcheck.sh

ENTRYPOINT ["/opt/carebridge/start.sh"]
CMD ["rabbitmq-server"]
