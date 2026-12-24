package dev.offlinecbdc;

import java.net.InetAddress;
import java.nio.file.*;
import java.security.KeyStore;
import java.security.cert.X509Certificate;
import org.apache.catalina.connector.Connector;
import org.apache.coyote.http11.Http11NioProtocol;
import org.apache.tomcat.util.net.SSLHostConfig;
import org.apache.tomcat.util.net.SSLHostConfigCertificate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.web.embedded.tomcat.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.context.annotation.*;

// The USB connector has its own credential. It never uses the settlement signing key.
@Configuration(proxyBeanMethods=false)
@ConditionalOnProperty(name="relay.mode",havingValue="SIMULATION")
class PhoneTls {
    @Bean
    @ConditionalOnProperty(name="RELAY_PHONE_STORE")
    WebServerFactoryCustomizer<TomcatServletWebServerFactory> usbConnector(
        @Value("${RELAY_PHONE_STORE}") String file,@Value("${RELAY_PHONE_PASSWORD}") String password) throws Exception {
        if(password.length()<20)throw new IllegalStateException("Missing phone TLS credential");
        KeyStore store=KeyStore.getInstance("PKCS12");
        try(var in=Files.newInputStream(Path.of(file))) { store.load(in,password.toCharArray()); }
        if(store.size()!=1 || !store.isKeyEntry("phone"))throw new IllegalStateException("Invalid phone TLS keystore");
        X509Certificate certificate=(X509Certificate)store.getCertificate("phone");
        certificate.checkValidity();
        if(certificate.getBasicConstraints()>=0 || certificate.getSubjectAlternativeNames()==null ||
            certificate.getSubjectAlternativeNames().stream().noneMatch(n->n.get(0).equals(7) && "127.0.0.1".equals(n.get(1))))
            throw new IllegalStateException("Expected a loopback server certificate");
        var tls=new SSLHostConfig();
        tls.setProtocols("TLSv1.2,+TLSv1.3");
        var key=new SSLHostConfigCertificate(tls,SSLHostConfigCertificate.Type.EC);
        key.setCertificateKeystore(store);
        key.setCertificateKeyAlias("phone");
        key.setCertificateKeyPassword(password);
        tls.addCertificate(key);
        var protocol=new Http11NioProtocol();
        protocol.setAddress(InetAddress.getByName("127.0.0.1"));
        protocol.setSSLEnabled(true);
        protocol.addSslHostConfig(tls);
        var connector=new Connector(protocol);
        connector.setPort(8443);
        connector.setSecure(true);
        connector.setScheme("https");
        return factory->factory.addAdditionalTomcatConnectors(connector);
    }
}
