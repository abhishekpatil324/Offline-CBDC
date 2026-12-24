package dev.offlinecbdc;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.security.cert.*;
import java.time.*;
import java.util.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.bouncycastle.asn1.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Opt-in Android hardware evidence. Never use a root supplied by the enrolling device. */
@Component
final class AndroidTrust {
    static final String OID="1.3.6.1.4.1.11129.2.1.17";
    private final Set<TrustAnchor> anchors=new HashSet<>();
    private final Path status;
    private final ObjectMapper json;
    AndroidTrust(@Value("${RELAY_ATTESTATION_ROOTS:}") String roots,
                 @Value("${RELAY_ATTESTATION_STATUS:}") String list,ObjectMapper json) throws Exception {
        this.json=json;
        if(roots.isBlank() && list.isBlank()) { status=null; return; }
        if(roots.isBlank() || list.isBlank()) throw new IllegalStateException("Incomplete attestation policy");
        status=Path.of(list);
        try(InputStream in=Files.newInputStream(Path.of(roots))) {
            for(var c:CertificateFactory.getInstance("X.509").generateCertificates(in))
                anchors.add(new TrustAnchor((X509Certificate)c,null));
        }
        if(anchors.isEmpty()) throw new IllegalStateException("No pinned Android attestation roots");
        blocked();
    }
    boolean strict(){ return status!=null; }
    private Set<String> blocked() throws IOException {
        Instant updated=Files.getLastModifiedTime(status).toInstant();
        if(updated.isBefore(Instant.now().minus(Duration.ofHours(24))) || updated.isAfter(Instant.now().plusSeconds(60)))
            throw new IOException("Stale local revocation snapshot");
        var entries=json.readTree(status.toFile()).path("entries");
        if(!entries.isObject())throw new IOException("Invalid revocation snapshot");
        Set<String> result=new HashSet<>();
        entries.fieldNames().forEachRemaining(s->result.add(new java.math.BigInteger(s,16).toString(16)));
        return result;
    }
    String verify(PublicKey key,UUID nonce,List<String> chain) {
        if(!strict()) return "LAB";
        try {
            if(nonce==null || chain==null || chain.size()<2 || chain.size()>8) throw new GeneralSecurityException();
            var factory=CertificateFactory.getInstance("X.509");
            Set<String> deny=blocked();
            var path=new ArrayList<X509Certificate>();
            for(var certificate:chain) {
                var c=(X509Certificate)factory.generateCertificate(new ByteArrayInputStream(Base64.getDecoder().decode(certificate)));
                c.checkValidity();
                if(deny.contains(c.getSerialNumber().toString(16))) throw new GeneralSecurityException();
                path.add(c);
            }
            X509Certificate leaf=path.getFirst();
            if(!Arrays.equals(leaf.getPublicKey().getEncoded(),key.getEncoded()) || leaf.getBasicConstraints()>=0)
                throw new GeneralSecurityException();
            // Require a direct attested leaf. Never trust a child extension below an attestation key.
            for(int i=1;i<path.size();i++)
                if(path.get(i).getExtensionValue(OID)!=null) throw new GeneralSecurityException();
            if(anchors.stream().anyMatch(a->a.getTrustedCert().equals(path.getLast()))) path.removeLast();
            var parameters=new PKIXParameters(anchors);
            parameters.setRevocationEnabled(false); // Android publishes its own status list, checked above.
            var verified=(PKIXCertPathValidatorResult)CertPathValidator.getInstance("PKIX")
                .validate(factory.generateCertPath(path),parameters);
            var root=verified.getTrustAnchor().getTrustedCert();
            root.checkValidity();
            if(deny.contains(root.getSerialNumber().toString(16))) throw new GeneralSecurityException();
            var desc=ASN1Sequence.getInstance(ASN1OctetString.getInstance(leaf.getExtensionValue(OID)).getOctets());
            if(desc.size()!=8 || !MessageDigest.isEqual(ASN1OctetString.getInstance(desc.getObjectAt(4)).getOctets(),
                nonce.toString().getBytes(StandardCharsets.US_ASCII))) throw new GeneralSecurityException();
            int level=ASN1Enumerated.getInstance(desc.getObjectAt(1)).intValueExact();
            int keyLevel=ASN1Enumerated.getInstance(desc.getObjectAt(3)).intValueExact();
            if(level<1 || level>2 || keyLevel<1 || keyLevel>2) throw new GeneralSecurityException();
            boolean locked=false;
            for(var field:ASN1Sequence.getInstance(desc.getObjectAt(7))) {
                var tag=ASN1TaggedObject.getInstance(field);
                if(tag.getTagNo()==704) {
                    var boot=ASN1Sequence.getInstance(tag,true);
                    locked=ASN1Boolean.getInstance(boot.getObjectAt(1)).isTrue() &&
                        ASN1Enumerated.getInstance(boot.getObjectAt(2)).intValueExact()==0;
                }
            }
            if(!locked)throw new GeneralSecurityException();
            return keyLevel==2?"STRONGBOX":"TEE";
        } catch(Exception invalid) { throw new IllegalArgumentException("ATTESTATION_REJECTED"); }
    }
}
