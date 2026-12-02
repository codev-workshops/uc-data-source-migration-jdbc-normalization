package com.workshop.loanservice.migration.admin;

import org.apache.catalina.connector.Connector;
import org.springframework.boot.web.embedded.tomcat.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;

/** A2: a second Tomcat connector for the admin page, bound to {@code app.admin.address} (loopback). */
public class AdminConnectorConfig implements WebServerFactoryCustomizer<TomcatServletWebServerFactory> {

    private final Connector connector = new Connector(TomcatServletWebServerFactory.DEFAULT_PROTOCOL);

    public AdminConnectorConfig(String address, int port) {
        connector.setPort(port);
        connector.setProperty("address", address);
    }

    @Override
    public void customize(TomcatServletWebServerFactory factory) {
        factory.addAdditionalTomcatConnectors(connector);
    }

    /** The bound port (also when {@code app.admin.port=0} in tests). */
    public int port() {
        return connector.getLocalPort();
    }
}
