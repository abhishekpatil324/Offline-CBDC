package dev.offlinecbdc;

import java.nio.file.*;
import java.io.*;
import java.security.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import dev.offlinecbdc.protocol.PeerProof;

@Component
@ConditionalOnProperty(name="relay.mode",havingValue="SIMULATION")
class LabIssuer {
    private final KeyPair keys;

    @org.springframework.beans.factory.annotation.Autowired
    LabIssuer(@Value("${RELAY_PEER_STORE:}") String path,@Value("${RELAY_PEER_PASSWORD:}") String password)
            throws GeneralSecurityException, IOException {
        if (path.isBlank()) { keys=null; return; }
        if (password.length()<20) throw new IllegalStateException("Missing local issuer credentials");
        KeyStore store=KeyStore.getInstance("PKCS12");
        try (InputStream input=Files.newInputStream(Path.of(path))) { store.load(input,password.toCharArray()); }
        keys=new KeyPair(store.getCertificate("peer").getPublicKey(),
            (PrivateKey)store.getKey("peer",password.toCharArray()));
        PeerProof.key(encoded());
        System.out.println("RELAY simulation issuer fingerprint · "+PeerProof.hash(encoded()));
    }
    LabIssuer(KeyPair keys) { this.keys=keys; }
    PublicKey key() {
        if (keys==null) throw new IllegalArgumentException("PEER_LAB_DISABLED");
        return keys.getPublic();
    }
    String encoded() { return PeerProof.encode(key().getEncoded()); }
    String sign(String body) {
        key();
        try {
            Signature signer=Signature.getInstance(PeerProof.ALGORITHM);
            signer.initSign(keys.getPrivate());
            return PeerProof.sign(body,signer);
        } catch(GeneralSecurityException e) { throw new IllegalStateException("Lab signer unavailable"); }
    }
}
