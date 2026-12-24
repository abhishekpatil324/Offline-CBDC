import com.google.zxing.BarcodeFormat;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.ReaderException;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import com.google.zxing.qrcode.QRCodeWriter;
import java.util.Base64;
import java.util.Map;
import java.util.Random;

// Compare two ways to read a generated image. No credentials or payment data are used.
public class CheckGeneratedQr {
    public static void main(String[] args) throws Exception {
        int[] sizes={100,360,720,1040};
        int failed=0;
        for(int i=0;i<120;i++){
            byte[] data=new byte[sizes[i%sizes.length]];
            new Random(i).nextBytes(data); // Fixed seeds for reproducible pixel patterns.
            String frame="Test."+Base64.getUrlEncoder().withoutPadding().encodeToString(data);
            var matrix=new QRCodeWriter().encode(frame,BarcodeFormat.QR_CODE,900,900);
            int[] pixels=new int[900*900];
            for(int k=0;k<pixels.length;k++)pixels[k]=matrix.get(k%900,k/900)?0xff000000:0xffffffff;
            var image=new BinaryBitmap(new HybridBinarizer(new RGBLuminanceSource(900,900,pixels)));
            var reader=new QRCodeReader();
            if(!reader.decode(image,Map.of(DecodeHintType.PURE_BARCODE,true)).getText().equals(frame))
                throw new AssertionError("Rendered QR mismatch at seed "+i);
            try {
                if(!reader.decode(image).getText().equals(frame))throw new AssertionError("Default QR mismatch at seed "+i);
            } catch(ReaderException e){
                if(failed==0)System.out.println("First default miss at seed "+i);
                failed++;
            }
        }
        System.out.println("120/120 generated squares decoded exactly. Default finder missed "+failed);
    }
}
