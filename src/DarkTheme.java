package capture;

import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.graphics.ImageData;
import org.eclipse.swt.graphics.RGB;

/** Recolor light SWT sections after printing, without changing the user's workbench. */
final class DarkTheme {
    private DarkTheme() {}

    static boolean isDark(Color c) {
        return c.getRed()*299 + c.getGreen()*587 + c.getBlue()*114 < 128000;
    }

    static void apply(ImageData data, int start, int end, IProgressMonitor monitor) throws InterruptedException {
        // SWT rasters use a small number of repeating colors. Cache them per export.
        int[] keys = new int[4096], values = new int[keys.length];
        java.util.Arrays.fill(keys, -1);
        int[] line = new int[data.width];
        for (int y=start; y<end; y++) {
            if (monitor.isCanceled()) throw new InterruptedException();
            data.getPixels(0,y,data.width,line,0);
            for (int x=0; x<line.length; x++) {
                int pixel=line[x];
                int slot=(pixel*0x9e3779b9) >>> 20;
                if (keys[slot]!=pixel || pixel==-1) {
                    keys[slot]=pixel;
                    values[slot]=data.palette.getPixel(convert(data.palette.getRGB(pixel)));
                }
                line[x]=values[slot];
            }
            data.setPixels(0,y,data.width,line,0);
        }
    }

    // Reverse lightness, preserve the hue of syntax, icons and alternating table rows.
    static RGB convert(RGB c) {
        int hi=Math.max(c.red,Math.max(c.green,c.blue));
        int lo=Math.min(c.red,Math.min(c.green,c.blue));
        double light=(hi+lo)/510.0;
        double chroma=(hi-lo)/255.0;
        double level=1-light;
        if (light>0.30 && light<0.81) level+=0.12*Math.sin((light-0.30)*Math.PI/0.51);
        int r=(int)Math.round(30+195*level);
        int g=(int)Math.round(32+197*level);
        int b=(int)Math.round(36+198*level);
        if (hi==lo) return new RGB(r,g,b);
        // Strong foreground colors need more contrast than quiet grid tints.
        double lift=Math.min(1,0.42+chroma*1.7);
        double weight=Math.min(1.0,chroma*1.5);
        return new RGB(channel(r,c.red,lo,hi,lift,weight),
                       channel(g,c.green,lo,hi,lift,weight),
                       channel(b,c.blue,lo,hi,lift,weight));
    }

    private static int channel(int base,int value,int lo,int hi,double lift,double weight) {
        double color=116+139.0*(value-lo)/(hi-lo);
        return (int)Math.round(base*(1-weight)+color*weight*lift);
    }
}
