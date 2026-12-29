FROM quay.io/keycloak/keycloak:26.8.0

COPY --chown=1000:0 infrastructure/keycloak/carebridge-realm.json /opt/keycloak/data/import/carebridge-realm.json

ENTRYPOINT ["/opt/keycloak/bin/kc.sh"]

CMD ["start", "--import-realm"]
