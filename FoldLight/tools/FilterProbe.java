// Feed the same Kotlin implementation used on the device into the Mesa test.
// Run in source-file mode with the compiled app classes and Kotlin stdlib.
import dev.gom.foldlight.SoftBlur;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.*;
public class FilterProbe {
    static BufferedImage half(BufferedImage src) {
        int w=(src.getWidth()+1)/2, h=(src.getHeight()+1)/2;
        BufferedImage dst=new BufferedImage(w,h,BufferedImage.TYPE_INT_ARGB);
        Graphics2D c=dst.createGraphics();
        c.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        c.drawImage(src,0,0,w,h,null);
        c.dispose();
        return dst;
    }
    public static void main(String[] args) throws Exception {
        int w=Integer.parseInt(args[0]),h=Integer.parseInt(args[1]);
        byte[] raw=Files.readAllBytes(Path.of(args[2]));
        if (raw.length!=w*h*4) throw new IllegalArgumentException("Expected RGBA");
        BufferedImage img=new BufferedImage(w,h,BufferedImage.TYPE_INT_ARGB);
        for(int y=0;y<h;y++)for(int x=0;x<w;x++) {
            int n=4*(y*w+x);
            img.setRGB(x,y,0xff000000|((raw[n]&255)<<16)|((raw[n+1]&255)<<8)|(raw[n+2]&255));
        }
        var blur=SoftBlur.INSTANCE;
        int[] aux=new int[((w+3)/4)*((h+3)/4)];
        for(int i=0;i<6;i++) {
            if(i<3) img=half(img);
            w=img.getWidth();
            h=img.getHeight();
            int[] pixels=img.getRGB(0,0,w,h,null,0,w);
            if(i>0) blur.filter(pixels,aux,w,h,i);
            img.setRGB(0,0,w,h,pixels,0,w);
            for(int j=0;j<pixels.length;j++) {
                int p=pixels[j];
                raw[j*4]=(byte)(p>>16);raw[j*4+1]=(byte)(p>>8);
                raw[j*4+2]=(byte)p;raw[j*4+3]=(byte)255;
            }
            Files.write(Path.of(args[3],"level"+i+".rgba"),Arrays.copyOf(raw,4*w*h));
        }
    }
}
