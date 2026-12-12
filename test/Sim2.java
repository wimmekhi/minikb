import com.wim.onerow.engine.Decoder;
import java.io.*; import java.util.*; import java.nio.file.*;
/** 句子级模拟：用《傲慢与偏见》正文，按顺序打字（带上一个词做上下文）。 args: noise useBigram bias calib */
public class Sim2 {
  public static void main(String[] a) throws Exception {
    Decoder d = new Decoder(); d.load(new FileInputStream("assets/en_dict.txt"));
    float noise=Float.parseFloat(a[0]); boolean bi=a[1].equals("1"); float bias=Float.parseFloat(a[2]); boolean cal=a[3].equals("1");
    if (bi) d.loadBigrams(new FileInputStream("assets/en_bigram.txt"));
    String txt=new String(Files.readAllBytes(Paths.get(a.length>4?a[4]:"/workspace/work/minuum/pg.txt")),"UTF-8").toLowerCase();
    String[] sents=txt.substring(20000,120000).split("[.!?;\"]");
    Random r=new Random(7); int N=0,t1=0,t3=0;
    for(String s:sents){ String prev=null;
      for(String w:s.trim().split("[^a-z']+")){ if(w.isEmpty()){prev=null;continue;}
        String k=w.replace("'",""); if(!d.isWord(k)){prev=null;continue;}
        List<Decoder.Tap> taps=new ArrayList<>();
        for(char ch:k.toCharArray()){float[] p=Decoder.keyPos(0,ch); taps.add(new Decoder.Tap(p[0]+bias+(float)(r.nextGaussian()*noise),0));}
        List<String> res=d.decode(0,taps,3,bi?prev:null);
        N++; if(!res.isEmpty()&&res.get(0).replace("'","").equals(k))t1++; for(String x:res) if(x.replace("'","").equals(k)){t3++;break;}
        if(cal) d.calibrate(0,taps,w);
        prev=w; if(N>=4000)break; }
      if(N>=4000)break; }
    System.out.printf("noise=%.2f bigram=%s bias=%.2f calib=%s  N=%d top1=%.1f%% top3=%.1f%%%n",noise,bi,bias,cal,N,100.0*t1/N,100.0*t3/N);
  }
}
