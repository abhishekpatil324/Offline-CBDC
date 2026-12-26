package dev.offlinecbdc.protocol;

import java.security.*;
import java.security.interfaces.ECPublicKey;
import java.security.spec.*;
import java.util.*;
import static java.nio.charset.StandardCharsets.US_ASCII;

/** Shared, bounded simulation protocol. All signed fields are ASCII without dots.
 * Times are UTC epoch seconds. Device certificates chain to the pre-pinned lab issuer. */
public final class PeerProof {
    private PeerProof() {}
    public static final long CAP=50_000, DAY=86400, WINDOW=600;
    public static final String ALGORITHM="SHA256withECDSA";
    public record Device(UUID id,String alias,PublicKey key,long expires) {}
    public record Request(UUID purchase,Device receiver,long paise,long issued,String mobileProof) {
        public boolean matchesMobile(String mobile) {
            if(mobileProof.isEmpty()) return false;
            String[] m=fields(mobileProof,"M1",5);
            return m[2].equals(mobileCommitment(m[1],mobile));
        }
    }
    public record Grant(UUID id,UUID device,long limit,long issued,long expires) {}
    public record Payment(Request request,Device sender,Grant grant,long signed) {}

    private static void require(boolean valid) {
        if (!valid) throw new IllegalArgumentException("INVALID_PROOF");
    }
    public static String encode(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
    private static byte[] decode(String value) {
        try {
            byte[] bytes=Base64.getUrlDecoder().decode(value);
            require(encode(bytes).equals(value));
            return bytes;
        } catch (IllegalArgumentException e) { throw new IllegalArgumentException("INVALID_ENCODING"); }
    }
    public static String hash(String data) {
        try { return encode(MessageDigest.getInstance("SHA-256").digest(data.getBytes(US_ASCII))); }
        catch (GeneralSecurityException e) { throw new IllegalStateException(e); }
    }
    public static PublicKey key(String value) {
        try {
            require(value.length()<=150);
            ECPublicKey k=(ECPublicKey)KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(decode(value)));
            AlgorithmParameters curve=AlgorithmParameters.getInstance("EC");
            curve.init(new ECGenParameterSpec("secp256r1"));
            ECParameterSpec spec=curve.getParameterSpec(ECParameterSpec.class);
            require(k.getParams().getCurve().equals(spec.getCurve()) && k.getParams().getGenerator().equals(spec.getGenerator())
                && k.getParams().getOrder().equals(spec.getOrder()) && encode(k.getEncoded()).equals(value));
            return k;
        } catch (GeneralSecurityException e) { throw new IllegalArgumentException("INVALID_KEY"); }
    }
    public static String sign(String body,Signature signer) {
        try {
            signer.update(body.getBytes(US_ASCII));
            return body+"."+encode(signer.sign());
        } catch (GeneralSecurityException e) { throw new IllegalStateException("SIGNING_FAILED"); }
    }
    private static void verify(String wire,PublicKey key) {
        try {
            int end=wire.lastIndexOf('.');
            Signature verifier=Signature.getInstance(ALGORITHM);
            verifier.initVerify(key);
            verifier.update(wire.substring(0,end).getBytes(US_ASCII));
            require(verifier.verify(decode(wire.substring(end+1))));
        } catch (GeneralSecurityException e) { throw new IllegalArgumentException("INVALID_SIGNATURE"); }
    }
    private static String[] fields(String wire,String type,int size) {
        require(wire!=null && wire.length()<=1400 && wire.matches("[a-zA-Z0-9_.-]+"));
        String[] f=wire.split("\\.",-1);
        require(f.length==size && type.equals(f[0]));
        return f;
    }
    private static String join(String[] f,int start,int count) {
        return String.join(".",Arrays.copyOfRange(f,start,start+count));
    }
    private static long number(String raw) {
        require(raw.matches("[1-9][0-9]{0,11}"));
        return Long.parseLong(raw);
    }
    private static UUID uuid(String raw) {
        require(raw.matches("[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}"));
        return UUID.fromString(raw);
    }

    public static String checkpoint(UUID device,UUID nonce,long time,UUID grant,String status) {
        require(Set.of("CLOCK","OPEN","CLOSED","SETTLED","EXPIRED","UNKNOWN","REVOKED").contains(status));
        return "T1."+device+"."+nonce+"."+time+"."+(grant==null?"none":grant)+"."+status;
    }
    public static void verifyCheckpoint(String wire,String expected,PublicKey issuer) {
        fields(wire,"T1",7);
        require(wire.startsWith(expected+"."));
        verify(wire,issuer);
    }
    public static String rotation(UUID previous,UUID next,UUID nonce,String issuer) {
        return "K1."+previous+"."+next+"."+nonce+"."+hash(issuer);
    }
    public static void verifyRotation(String wire,String expected,PublicKey key) {
        fields(wire,"K1",6);
        require(wire.startsWith(expected+"."));
        verify(wire,key);
    }
    public static String renewal(UUID device,UUID nonce,String certificate) {
        return "N1."+device+"."+nonce+"."+hash(certificate);
    }
    public static void verifyRenewal(String wire,String expected,PublicKey device) {
        fields(wire,"N1",5);
        require(wire.startsWith(expected+"."));
        verify(wire,device);
    }
    public static String enrollment(UUID device,String alias,String publicKey,String issuer) {
        return "E1."+device+"."+alias+"."+publicKey+"."+hash(issuer);
    }
    public static Device enrolled(String wire,String issuer) {
        String[] f=fields(wire,"E1",6);
        require(f[2].matches("[a-z0-9_]{3,40}") && f[4].equals(hash(issuer)));
        PublicKey device=key(f[3]);
        verify(wire,device);
        return new Device(uuid(f[1]),f[2],device,0);
    }
    public static String certificateBody(Device d,long expires) {
        return "C1."+d.id()+"."+d.alias()+"."+encode(d.key().getEncoded())+"."+expires;
    }
    public static Device certificate(String wire,PublicKey issuer,long now) {
        String[] f=fields(wire,"C1",6);
        verify(wire,issuer);
        long exp=number(f[4]);
        require(f[2].matches("[a-z0-9_]{3,40}") && exp>now);
        return new Device(uuid(f[1]),f[2],key(f[3]),exp);
    }
    public static String grantBody(UUID id,UUID device,long limit,long issued,long expires) {
        return "G1."+id+"."+device+"."+limit+"."+issued+"."+expires;
    }
    public static String reserveBody(UUID id,UUID device,long paise) {
        return "L1."+id+"."+device+"."+paise;
    }
    public static void reserve(String wire,UUID id,UUID device,long paise,PublicKey key) {
        fields(wire,"L1",5);
        require(wire.startsWith(reserveBody(id,device,paise)+"."));
        verify(wire,key);
    }
    public static Grant grant(String wire,PublicKey issuer,long now) {
        String[] f=fields(wire,"G1",7);
        verify(wire,issuer);
        Grant g=new Grant(uuid(f[1]),uuid(f[2]),number(f[3]),number(f[4]),number(f[5]));
        require(g.limit<=CAP && g.issued<=now+60 && now<g.expires && g.expires>g.issued && g.expires-g.issued<=DAY);
        return g;
    }
    public static String requestBody(UUID id,long paise,long time,String certificate) {
        return "R1."+id+"."+paise+"."+time+"."+certificate;
    }
    // A commitment protects against accidental disclosure only. A phone number is guessable.
    private static String mobileCommitment(String certificateHash,String mobile) {
        require(mobile!=null && mobile.matches("[6-9][0-9]{9}"));
        return hash("RELAY.mobile.v1."+certificateHash+"."+mobile);
    }
    public static String mobileBody(String certificate,String mobile,long issued) {
        String binding=hash(certificate);
        return "M1."+binding+"."+mobileCommitment(binding,mobile)+"."+issued;
    }
    public static void verifyMobile(String proof,String certificate,PublicKey issuer,long at) {
        String[] f=fields(proof,"M1",5);
        require(hash(certificate).equals(f[1]) && decode(f[2]).length==32);
        verify(proof,issuer);
        long issued=number(f[3]);
        require(issued<=at+60 && at<issued+DAY);
    }
    public static String mobileRequestBody(UUID id,long paise,long time,String certificate,String proof) {
        return "R2."+id+"."+paise+"."+time+"."+certificate+"."+proof;
    }
    private static Request parseRequest(String wire,PublicKey issuer,long now) {
        boolean mobile=wire!=null && wire.startsWith("R2.");
        String[] f=mobile?fields(wire,"R2",16):fields(wire,"R1",11);
        String cert=join(f,4,6);
        Device receiver=certificate(cert,issuer,now);
        verify(wire,receiver.key);
        String proof=mobile?join(f,10,5):"";
        Request r=new Request(uuid(f[1]),receiver,number(f[2]),number(f[3]),proof);
        if(mobile) verifyMobile(proof,cert,issuer,r.issued);
        require(r.paise<=CAP && r.issued<=now+60);
        return r;
    }
    public static Request request(String wire,PublicKey issuer,long now) {
        Request r=parseRequest(wire,issuer,now);
        require(now<=r.issued+WINDOW);
        if(!r.mobileProof.isEmpty()) require(now<number(fields(r.mobileProof,"M1",5)[3])+DAY);
        return r;
    }
    public static String paymentBody(String request,long time,String certificate,String grant) {
        return "P1."+hash(request)+"."+time+"."+certificate+"."+grant;
    }
    public static Payment payment(String request,String wire,PublicKey issuer,long now) {
        Payment p=parsePayment(request,wire,issuer,now);
        require(p.request.paise<=PeerLimits.spend(p.grant,Math.max(p.request.issued,p.signed)));
        return p;
    }
    private static Payment parsePayment(String request,String wire,PublicKey issuer,long now) {
        Request r=parseRequest(request,issuer,now);
        String[] f=fields(wire,"P1",17);
        require(hash(request).equals(f[1]));
        Device payer=certificate(join(f,3,6),issuer,now);
        verify(wire,payer.key);
        Grant g=grant(join(f,9,7),issuer,now);
        long time=number(f[2]);
        require(g.device.equals(payer.id) && !r.receiver.id.equals(payer.id) && !r.receiver.alias.equals(payer.alias));
        require(time>=r.issued-60 && time<=r.issued+WINDOW && time<=now+60 &&
            time>=g.issued-60 && time<g.expires && r.paise<=PeerLimits.spend(g,time));
        return new Payment(r,payer,g,time);
    }
    public static String receiptBody(String payment,long time) {
        return "A1."+hash(payment)+"."+time;
    }
    public static String postedBody(UUID journal,UUID purchase,long paise,String paymentHash,String receipt) {
        return "S1."+journal+"."+purchase+"."+paise+"."+paymentHash+"."+hash(receipt);
    }
    public static void confirmPosted(String wire,String expected,PublicKey issuer) {
        fields(wire,"S1",7);
        require(wire.startsWith(expected+"."));
        verify(wire,issuer);
    }
    public static Payment receipt(String request,String payment,String receipt,PublicKey issuer,long now) {
        Payment p=parsePayment(request,payment,issuer,now);
        long accepted=verifyReceipt(p,payment,receipt,now);
        // Use the latest signed exchange time, never a later network retry time.
        require(p.request.paise<=PeerLimits.spend(p.grant,Math.max(accepted,Math.max(p.signed,p.request.issued))));
        return p;
    }
    private static long verifyReceipt(Payment p,String payment,String receipt,long now) {
        String[] f=fields(receipt,"A1",4);
        verify(receipt,p.request.receiver.key);
        long time=number(f[2]);
        require(hash(payment).equals(f[1]) && time>=p.signed-60 && time<=now+60 &&
            time>=p.request.issued-60 && time<=p.request.issued+WINDOW && time<p.grant.expires);
        if(!p.request.mobileProof.isEmpty())
            require(Math.max(time,p.signed)<number(fields(p.request.mobileProof,"M1",5)[3])+DAY);
        return time;
    }

    // A signed, immutable journal may predate today's acceptance policy. Only recover
    // the original payment and receipt after independently checking issuer confirmation.
    public static void recoverPosted(String request,String payment,String receipt,PublicKey issuer,
                                     UUID journal,UUID purchase,long paise,String proof) {
        confirmPosted(proof,postedBody(journal,purchase,paise,hash(payment),receipt),issuer);
        long accepted=number(fields(receipt,"A1",4)[2]);
        Payment p=parsePayment(request,payment,issuer,accepted);
        verifyReceipt(p,payment,receipt,accepted);
        require(p.request.purchase.equals(purchase) && p.request.paise==paise);
    }
}
