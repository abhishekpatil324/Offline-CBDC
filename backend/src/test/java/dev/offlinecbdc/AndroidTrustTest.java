package dev.offlinecbdc;

import tools.jackson.databind.ObjectMapper;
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
    private String packageId="dev.offlinecbdc.relay";
    private int authTag=504;
    private int origin=0;
    private final String signerDigest="a3".repeat(32);
    byte[] cert(KeyPair signer,KeyPair subject,UUID nonce,int level,boolean locked) throws Exception {
        boolean ca=nonce==null;
        var builder=new JcaX509v3CertificateBuilder(root,BigInteger.valueOf(ca?1:2),
            Date.from(Instant.now().minusSeconds(120)),Date.from(Instant.now().plusSeconds(600)),
            ca?root:new X500Name("CN=Fixture"),subject.getPublic());
        builder.addExtension(Extension.basicConstraints,true,new BasicConstraints(ca));
        if(!ca) {
            var boot=new DERSequence(new ASN1Encodable[]{new DEROctetString(new byte[32]),ASN1Boolean.getInstance(locked),
                new ASN1Enumerated(0),new DEROctetString(new byte[32])});
            var pkg=new DERSequence(new ASN1Encodable[]{new DEROctetString(packageId.getBytes(java.nio.charset.StandardCharsets.UTF_8)),new ASN1Integer(1)});
            var app=new DERSequence(new ASN1Encodable[]{new DERSet(pkg),new DERSet(new DEROctetString(HexFormat.of().parseHex(signerDigest)))});
            var software=new DERSequence(new DERTaggedObject(true,709,new DEROctetString(app.getEncoded())));
            var hardware=new DERSequence(new ASN1Encodable[]{new DERTaggedObject(true,authTag,new ASN1Integer(3)),
                new DERTaggedObject(true,702,new ASN1Integer(origin)),new DERTaggedObject(true,704,boot)});
            builder.addExtension(new ASN1ObjectIdentifier(AndroidTrust.OID),false,new DERSequence(new ASN1Encodable[]{
                new ASN1Integer(300),new ASN1Enumerated(level),new ASN1Integer(300),new ASN1Enumerated(level),
                new DEROctetString(nonce.toString().getBytes(java.nio.charset.StandardCharsets.US_ASCII)),
                new DEROctetString(new byte[0]),software,hardware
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
        assertThrows(IllegalStateException.class,()->new AndroidTrust(roots.toString(),status.toString(),"",new ObjectMapper()));
        var policy=new AndroidTrust(roots.toString(),status.toString(),signerDigest,new ObjectMapper());
        String authority=Base64.getEncoder().encodeToString(anchor);
        var chain=List.of(Base64.getEncoder().encodeToString(cert(ca,phone,nonce,1,true)),authority);
        var verified=policy.verify(phone.getPublic(),nonce,chain);
        assertEquals("TEE",verified.level());
        policy.recheck(verified.app(),verified.root(),verified.serials(),verified.until());
        assertThrows(IllegalArgumentException.class,()->policy.recheck(verified.app(),verified.root(),verified.serials(),0));
        var wrongSigner=new AndroidTrust(roots.toString(),status.toString(),"b1".repeat(32),new ObjectMapper());
        assertThrows(IllegalArgumentException.class,()->wrongSigner.verify(phone.getPublic(),nonce,chain));
        packageId="dev.offlinecbdc.other";
        var wrongPackage=List.of(Base64.getEncoder().encodeToString(cert(ca,phone,nonce,1,true)),authority);
        assertThrows(IllegalArgumentException.class,()->policy.verify(phone.getPublic(),nonce,wrongPackage));
        packageId="dev.offlinecbdc.relay";
        for(int tag:new int[]{503,505,506}){
            authTag=tag;
            var missingAuth=List.of(Base64.getEncoder().encodeToString(cert(ca,phone,nonce,1,true)),authority);
            assertThrows(IllegalArgumentException.class,()->policy.verify(phone.getPublic(),nonce,missingAuth));
        }
        authTag=504;
        origin=2;
        var imported=List.of(Base64.getEncoder().encodeToString(cert(ca,phone,nonce,1,true)),authority);
        assertThrows(IllegalArgumentException.class,()->policy.verify(phone.getPublic(),nonce,imported));
        origin=0;
        assertThrows(IllegalArgumentException.class,()->policy.verify(phone.getPublic(),UUID.randomUUID(),chain));
        assertThrows(IllegalArgumentException.class,()->policy.verify(ca.getPublic(),nonce,chain));
        assertThrows(IllegalArgumentException.class,()->policy.verify(phone.getPublic(),nonce,null));
        for(byte[] invalid:List.of(cert(ca,phone,nonce,0,true),cert(ca,phone,nonce,1,false),
                cert(PeerTransfersTest.pair(),phone,nonce,1,true))) {
            var bad=List.of(Base64.getEncoder().encodeToString(invalid),authority);
            assertThrows(IllegalArgumentException.class,()->policy.verify(phone.getPublic(),nonce,bad));
        }
        Files.writeString(status,"{\"entries\":{\"02\":{}}}");
        assertThrows(IllegalArgumentException.class,()->policy.recheck(verified.app(),verified.root(),verified.serials(),verified.until()));
        assertThrows(IllegalArgumentException.class,()->policy.verify(phone.getPublic(),nonce,chain));
        Files.writeString(status,"{\"entries\":{}}");
        Files.setLastModifiedTime(status,java.nio.file.attribute.FileTime.from(Instant.now().minusSeconds(90000)));
        assertThrows(IllegalArgumentException.class,()->policy.verify(phone.getPublic(),nonce,chain));
    }
}
