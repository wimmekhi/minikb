import com.wim.onerow.engine.*;
import java.io.*; import java.util.*; import java.nio.file.*;
/** 中文模拟：args mode(0单行/1全键) noise [beam] */
public class SimZh {
  public static void main(String[] a) throws Exception {
    Decoder d = new Decoder(); // 只用来算空间似然
    PinyinDecoder z = new PinyinDecoder();
    long t0=System.currentTimeMillis(); z.load(new FileInputStream("assets/zh_dict.txt")); if(!"nobi".equals(System.getenv("ZB"))) z.loadBigrams(new FileInputStream("assets/zh_bigram.txt")); long tl=System.currentTimeMillis()-t0;
    int mode=Integer.parseInt(a[0]); float noise=Float.parseFloat(a[1]); if(a.length>2) z.beam=Float.parseFloat(a[2]);
    List<String> lines=Files.readAllLines(Paths.get("/workspace/work/minuum/zh_test.txt"));
    Random r=new Random(3); int W=0,w1=0,w3=0,S=0,s1=0; long dt=0; int calls=0; int chars=0, charOk=0;
    for(int rep=0;rep<4;rep++) for(String l:lines){ String[] p=l.split("\t"); String sent=p[0]; String[] py=p[1].split(" "), seg=p[2].split(" ");
      for(int i=0;i<py.length;i++){ List<Decoder.Tap> taps=mk(py[i],mode,noise,r);
        long t=System.nanoTime(); List<PinyinDecoder.Cand> c=z.decode(d.tapLogLik(mode,taps),12); dt+=System.nanoTime()-t; calls++;
        W++; int rank=-1; for(int j=0;j<c.size()&&j<3;j++) if(c.get(j).text.equals(seg[i])&&c.get(j).consumed==taps.size()){rank=j;break;}
        if(rank==0)w1++; if(rank>=0)w3++; }
      List<Decoder.Tap> taps=mk(String.join("",py),mode,noise,r);
      long t=System.nanoTime(); List<PinyinDecoder.Cand> c=z.decode(d.tapLogLik(mode,taps),12); dt+=System.nanoTime()-t; calls++;
      S++; String got=c.get(0).text; if(got.equals(sent))s1++;
      chars+=sent.length(); for(int j=0;j<Math.min(got.length(),sent.length());j++) if(got.charAt(j)==sent.charAt(j))charOk++;
      if(rep==0&&a.length>3) System.out.println(sent+" -> "+got+"  | "+c.get(0).pinyin);
    }
    System.out.printf("load=%dms n=%d mode=%d noise=%.2f beam=%.0f  词:首选%.1f%% 前三%.1f%%  整句:全对%.1f%% 字对齐%.1f%%  平均%.1fms%n",tl,z.size(),mode,noise,z.beam,100.0*w1/W,100.0*w3/W,100.0*s1/S,100.0*charOk/chars,dt/1e6/calls);
  }
  static List<Decoder.Tap> mk(String s,int mode,float noise,Random r){ List<Decoder.Tap> t=new ArrayList<>();
    for(char ch:s.toCharArray()){ float[] p=Decoder.keyPos(mode,ch); float nz=mode==0?noise:noise*0.45f;
      t.add(new Decoder.Tap(p[0]+(float)(r.nextGaussian()*nz), mode==0?0:p[1]+(float)(r.nextGaussian()*nz))); } return t; }
}
