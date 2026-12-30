import de.bb6.kreuzwuerfel.game.*;import java.util.*;
public class Sim{ static void ck(boolean b,String m){if(!b)throw new RuntimeException(m);}
public static void main(String[] a)throws Exception{
 for(int v=0;v<7;v++){Board b=Board.of(v);int st=0;Set<Integer> lc=new HashSet<>();Set<String> all=new HashSet<>();
  for(int r=0;r<4;r++){Set<Integer> s=new HashSet<>();for(int c=0;c<11;c++){s.add(b.num[r][c]);all.add(b.color[r][c]+"/"+b.num[r][c]);if(b.step[r][c])st++;}ck(s.size()==11,"nums"+v+r);lc.add(b.lockColor(r));}
  ck(all.size()==44,"cells "+v+" "+all.size());ck(lc.size()==4,"locks"+v);ck(st==(v==3?11:0),"steps");}
 // Regeln
 boolean[] cl=new boolean[4];
 Sheet s=new Sheet(Board.of(0));for(int c:new int[]{0,1,2,3}){s.cross(c);}ck(!s.canCross(10,cl,false),"4");s.cross(4);ck(s.canCross(10,cl,false)&&!s.canCross(10,cl,true)&&!s.canCross(3,cl,false),"5");s.cross(10);ck(s.crosses(0)==7&&s.score()==28,"lock");
 s=new Sheet(Board.of(4));for(int c=3;c<=8;c++)s.cross(100+c);s.cross(110);int n=s.crosses(1);ck(s.crosses(2)==1,"link4 "+s.crosses(2));s.cross(2);ck(s.crosses(1)==n+1,"Kette in geschlossene Reihe");
 s=new Sheet(Board.of(5));s.cross(3);ck(s.canCross(1003,cl,false),"twin");s.cross(1003);ck(!s.canCross(1003,cl,false)&&s.crosses(0)==2,"t2");s.cross(5);ck(!s.canCross(1003,cl,false),"t3");
 s=new Sheet(Board.of(5));for(int c=0;c<10;c++){s.cross(c);s.cross(1000+c);}s.cross(10);ck(s.crosses(0)==22&&s.score()==136,"A max");
 s=new Sheet(Board.of(6));for(int r=0;r<4;r++)for(int c=0;c<11;c++)s.cross(r*100+c);ck(s.score()==4*136,"B max");
 s=new Sheet(Board.of(3));for(int r=0;r<4;r++)for(int c=0;c<11;c++)s.cross(r*100+c);ck(s.score()==4*78+66,"Treppe");
 // gleichzeitig schließen beendet nach Weiß
 Game g=new Game(new String[]{"a","b"},new int[]{0,0},0,false,false,1);g.current=0;for(int p=0;p<2;p++)for(int r=0;r<2;r++)for(int c=0;c<5;c++)g.sheets[p].cross(r*100+c);
 g.rollFixed(6,6,1,1,1,1);ck(g.act(0,"white",10)==null,"x");ck(g.phase==Game.WHITE&&g.act(1,"white",110)==null&&g.phase==Game.OVER&&g.closedCount()==2,"ende");
 g=new Game(new String[]{"a","b"},new int[]{0,0},0,false,false,1);g.current=0;g.rollFixed(1,2,1,1,1,1);ck(g.act(1,"white",-1)==null&&g.act(0,"white",-1)==null&&g.phase==Game.COLOR&&g.passIsMiss()&&g.act(0,"color",-1)==null&&g.sheets[0].miss==1&&g.current==1,"miss");
 for(int v=0;v<7;v++)for(int pl=2;pl<=4;pl+=2){int win=0,N=1500;double sm=0,ez=0,t=0;for(int i=0;i<N;i++){int[] lv=new int[pl];String[] nm=new String[pl];for(int p=0;p<pl;p++){lv[p]=p%2==0?2:1;nm[p]="p"+p;}
   Random r=new Random(i);g=new Game(nm,lv,v,i%5==0,i%3==0,i);int k=0;while(g.phase!=Game.OVER){ck(Ai.step(g,r)&&k++<5000,"stuck");if(i%50==0){Game h=Game.fromJson(new org.json.JSONObject(g.toJson().toString()));ck(h.toJson().toString().equals(g.toJson().toString()),"json");}}
   if(g.level[g.ranking().get(0)]==2)win++;sm+=g.sheets[0].score();ez+=g.sheets[1].score();t+=g.turns;}
  System.out.printf("%s %dS: schlau gewinnt %d%%, %.0f vs %.0f, %.0f Züge%n",Board.NAME[v],pl,win*100/N,sm/N,ez/N,t/N);}
}}
