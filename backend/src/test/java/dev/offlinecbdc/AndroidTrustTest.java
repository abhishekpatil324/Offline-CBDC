package dev.offlinecbdc;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigInteger;
import java.nio.file.*;
import java.security.*;
import java.time.Instant;
import java.util.*;
import org.bouncycastle.asn1.*;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x509.BasicConstraints;
import org.bouncycastle.asn1.x509.Extension;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class AndroidTrustTest {
    @TempDir Path dir;
    private final X500Name root=new X500Name("CN=Test only");
    byte[] cert(KeyPair signer,KeyPair subject,UUID nonce,int level,boolean locked) throws Exception {
        boolean ca=nonce==null;
        var builder=new JcaX509v3CertificateBuilder(root,BigInteger.valueOf(ca?1:2),
            Date.from(Instant.now().minusSeconds(120)),Date.from(Instant.now().plusSeconds(600)),
            ca?root:new X500Name("CN=Fixture"),subject.getPublic());
        builder.addExtension(Extension.basicConstraints,true,new BasicConstraints(ca));
        if(!ca) {
            var boot=new DERSequence(new ASN1Encodable[]{new DEROctetString(new byte[32]),ASN1Boolean.getInstance(locked),
                new ASN1Enumerated(0),new DEROctetString(new byte[32])});
            builder.addExtension(new ASN1ObjectIdentifier(AndroidTrust.OID),false,new DERSequence(new ASN1Encodable[]{
                new ASN1Integer(300),new ASN1Enumerated(level),new ASN1Integer(300),new ASN1Enumerated(level),
                new DEROctetString(nonce.toString().getBytes(java.nio.charset.StandardCharsets.US_ASCII)),
                new DEROctetString(new byte[0]),new DERSequence(),new DERSequence(new DERTaggedObject(true,704,boot))
            }));
        }
        return builder.build(new JcaContentSignerBuilder("SHA256withECDSA").build(signer.getPrivate())).getEncoded();
    }
    @Test void strictModeRequiresFreshTrustedEvidence() throws Exception {
        var ca=PeerTransfersTest.pair();
        var phone=PeerTransfersTest.pair();
        var nonce=UUID.randomUUID();
        var roots=dir.resolve("roots");
        byte[] anchor=cert(ca,ca,null,0,false);
        Files.write(roots,anchor);
        var status=dir.resolve("status");
        Files.writeString(status,"{\"entries\":{}}");
        var policy=new AndroidTrust(roots.toString(),status.toString(),new ObjectMapper());
        String authority=Base64.getEncoder().encodeToString(anchor);
        var chain=List.of(Base64.getEncoder().encodeToString(cert(ca,phone,nonce,1,true)),authority);
        assertEquals("TEE",policy.verify(phone.getPublic(),nonce,chain));
        assertThrows(IllegalArgumentException.class,()->policy.verify(phone.getPublic(),UUID.randomUUID(),chain));
        assertThrows(IllegalArgumentException.class,()->policy.verify(ca.getPublic(),nonce,chain));
        assertThrows(IllegalArgumentException.class,()->policy.verify(phone.getPublic(),nonce,null));
        for(byte[] invalid:List.of(cert(ca,phone,nonce,0,true),cert(ca,phone,nonce,1,false),
                cert(PeerTransfersTest.pair(),phone,nonce,1,true))) {
            var bad=List.of(Base64.getEncoder().encodeToString(invalid),authority);
            assertThrows(IllegalArgumentException.class,()->policy.verify(phone.getPublic(),nonce,bad));
        }
        Files.writeString(status,"{\"entries\":{\"02\":{}}}");
        assertThrows(IllegalArgumentException.class,()->policy.verify(phone.getPublic(),nonce,chain));
        Files.writeString(status,"{\"entries\":{}}");
        Files.setLastModifiedTime(status,java.nio.file.attribute.FileTime.from(Instant.now().minusSeconds(90000)));
        assertThrows(IllegalArgumentException.class,()->policy.verify(phone.getPublic(),nonce,chain));
    }
}
