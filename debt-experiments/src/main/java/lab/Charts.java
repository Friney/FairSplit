package lab;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import static lab.Report.Point;

final class Charts {
    static final Color ink=new Color(0x152c49),muted=new Color(0x536781),grid=new Color(0xdee6ef);
    static final Map<String,Color> colors=new LinkedHashMap<>();
    static {
        colors.put("GREEDY",new Color(0x2263c3));colors.put("EXACT",new Color(0x008475));
        colors.put("BNB",new Color(0x9d345c));colors.put("DP",new Color(0x117d97));
        colors.put("HYBRID",new Color(0x475569));
        colors.put("GA",new Color(0x834ebe));colors.put("SA",new Color(0xd16223));
    }
    static void smooth(Graphics2D g){
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
    }
    static void text(Graphics2D g,String s,int x,int y,int size,Color color){
        g.setColor(color);g.setFont(new Font("SansSerif",size>=18?Font.BOLD:Font.PLAIN,size));g.drawString(s,x,y);
    }
    static void plot(Graphics2D g,int w,int h,List<Point> points,boolean quality){
        smooth(g);g.setColor(Color.WHITE);g.fillRect(0,0,w,h);
        int font=Math.max(12,Math.min(23,w/95)),left=font*5,bottom=h-font*4,top=font*6;
        text(g,quality?"Качество  ·  % от оптимума":"Среднее время  ·  мс",18,font*2,font+5,ink);
        int i=0;
        var active=colors.entrySet().stream().filter(e->points.stream().anyMatch(p->p.key().method().equals(e.getKey()))).toList();
        for(var e:active)text(g,e.getKey(),18+i++*font*6,font*4,font,e.getValue());
        var categories=new LinkedHashSet<String>();
        double max=quality?100:.001;
        for(Point p:points){
            categories.add(label(p));if(!quality && p.time()!=null)max=Math.max(max,p.time());
        }
        for(i=0;i<=4;i++){
            int y=bottom-(bottom-top)*i/4;
            g.setColor(grid);g.drawLine(left,y,w-10,y);
            text(g,String.format(Locale.ROOT,"%.3g",max*i/4),4,y+4,font,muted);
        }
        double slot=(w-left-10.0)/Math.max(1,categories.size());
        int idx=0;
        for(String label:categories){
            int x=left+(int)(slot*idx++);
            if(idx%Math.max(1,(int)Math.ceil(font*6/slot))==0 || idx==1)text(g,label,x+1,bottom+font+5,font,ink);
            int m=0;
            for(var e:active){
                double width=slot*.9/active.size();
                int xx=x+(int)(slot*.05+width*m++);
                for(var p:points)if(label(p).equals(label) && p.key().method().equals(e.getKey())){
                    Double v=quality?p.quality():p.time();if(v==null)continue;
                    int bar=(int)Math.round((bottom-top)*v/max);
                    g.setColor(e.getValue());g.fillRoundRect(xx,bottom-bar,Math.max(1,(int)(width*.83)),bar,5,5);
                    if(width>=font*4.8)text(g,String.format(Locale.ROOT,"%.3g",v),xx,bottom-bar-3,font-1,ink);
                }
            }
        }
        text(g,"n / уровень    ·    пропуск — нет оценки",left,h-9,font,muted);
    }
    static String label(Point p){var k=p.key();return k.factor().equals("n")?"n="+k.n():k.n()+"/"+k.level();}
    static void export(List<Point> points,Path dir)throws IOException{
        Files.createDirectories(dir);
        var factors=new LinkedHashSet<String>();points.forEach(p->factors.add(p.key().factor()));
        for(String f:factors)for(boolean q:new boolean[]{false,true}){
            var ps=points.stream().filter(p->p.key().factor().equals(f)).toList();
            int width=Math.max(1920,ps.size()*80);
            var image=new BufferedImage(Math.min(3840,width),1080,BufferedImage.TYPE_INT_RGB);
            Graphics2D g=image.createGraphics();plot(g,image.getWidth(),1080,ps,q);g.dispose();
            ImageIO.write(image,"png",dir.resolve((q?"quality":"time")+"-"+f+".png").toFile());
        }
    }
}
