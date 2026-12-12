import com.wim.onerow.engine.Decoder;
import java.io.*; import java.util.*;
public class Sim {
  public static void main(String[] a) throws Exception {
    Decoder d = new Decoder(); d.load(new FileInputStream("assets/en_dict.txt"));
    int mode = a[0].equals("full") ? Decoder.MODE_FULL : Decoder.MODE_SINGLE;
    float noise = Float.parseFloat(a[1]);
    if (a.length > 2) { if (mode==0) d.sigmaSingle = Float.parseFloat(a[2]); else d.sigmaFull=Float.parseFloat(a[2]); }
    if (a.length > 3) d.completionPenalty = Float.parseFloat(a[3]);
    // 按词频采样 token（前 20000 词）
    BufferedReader br = new BufferedReader(new FileReader("assets/en_dict.txt"));
    List<String> w = new ArrayList<>(); List<Long> c = new ArrayList<>(); String l; long tot=0;
    while ((l=br.readLine())!=null && w.size()<20000){ String[] p=l.split(" "); w.add(p[0]); long x=Long.parseLong(p[1]); c.add(x); tot+=x; }
    Random r = new Random(42); int N=3000, top1=0, top3=0, letters=0;
    for (int t=0;t<N;t++){
      long pick=(long)(r.nextDouble()*tot); int i=0; while(pick>=c.get(i)){pick-=c.get(i);i++;}
      String word=w.get(i); String k=word.replace("'","");
      List<Decoder.Tap> taps=new ArrayList<>();
      for(char ch:k.toCharArray()){ float[] pp=Decoder.keyPos(mode,ch); taps.add(new Decoder.Tap(pp[0]+(float)(r.nextGaussian()*noise), pp[1]+(mode==0?0:(float)(r.nextGaussian()*noise)))); }
      List<String> res=d.decode(mode,taps,3);
      if(!res.isEmpty()&&res.get(0).equals(word))top1++; if(res.contains(word))top3++;
    }
    System.out.printf("mode=%s noise=%.2f top1=%.1f%% top3=%.1f%%%n",a[0],noise,100.0*top1/N,100.0*top3/N);
  }
}
