import de.bb6.budenbummel.game.*;
import java.util.*;
public class SimTest {
  public static void main(String[] a) throws Exception {
    Random r = new Random(1);
    int overs=0, totalTurns=0, bankr=0;
    for (int g=0; g<3000; g++) {
      int n = 2 + r.nextInt(5);
      String[] names = new String[n]; for (int i=0;i<n;i++) names[i]="P"+i;
      boolean[] comp=new boolean[n]; for(int i=0;i<n;i++) comp[i]=true; Game G = new Game(names, comp, r.nextInt(2), r.nextBoolean(), r.nextBoolean(), r.nextInt(3)==0?10:0, r.nextLong());
      int steps=0;
      while (G.phase != Game.OVER && steps < 20000) {
        steps++;
        if (r.nextInt(3)>0) { Object[] ac = Ai.next(G); if(!Ai.apply(G, ac)) throw new RuntimeException("ai "+ac[0]); continue; }
        switch (G.phase) {
          case Game.ROLL: G.roll(); break;
          case Game.BUY: G.buy(r.nextBoolean()); break;
          case Game.CARD: G.useCard(); break;
          case Game.CHOOSE: if(!G.choose(G.targets.get(r.nextInt(G.targets.size())))) throw new RuntimeException("choose"); break;
          case Game.DONE: G.done(); break;
        }
        if (r.nextInt(50)==0) G = Game.fromJson(new org.json.JSONObject(G.toJson().toString()));
        int sum=G.pot; for (int m: G.money){ if(m<0) throw new RuntimeException("neg "+G.log.subList(Math.max(0,G.log.size()-6),G.log.size())); sum+=m;}
      }
      if (G.phase==Game.OVER) overs++;
      if (G.bankrupt>=0) bankr++;
      totalTurns += G.turns;
      if (g==0) { System.out.println(G.message); System.out.println(G.log.subList(Math.max(0,G.log.size()-12),G.log.size())); }
    }
    System.out.println("over="+overs+" bankrupt="+bankr+" avgTurns="+totalTurns/3000.0);
  }
}
