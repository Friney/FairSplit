package lab;

import javax.swing.*;
import javax.swing.table.*;
import javax.swing.event.*;
import java.awt.*;
import java.awt.geom.*;
import java.io.*;
import java.nio.file.*;
import java.math.BigDecimal;
import java.util.*;
import java.util.List;
import static lab.Charts.*;

final class Views {
    static JTable table(){
        JTable t=new JTable(){
            public boolean isCellEditable(int r,int col){return false;}
        };
        t.setAutoCreateRowSorter(true);t.setRowHeight(25);t.setGridColor(grid);
        t.setSelectionBackground(new Color(0xdbeafe));t.setSelectionForeground(ink);
        t.getTableHeader().setPreferredSize(new Dimension(0,30));
        return t;
    }
    static final Map<String,String> labels=Map.ofEntries(
            Map.entry("method","Метод"),Map.entry("factor","Фактор"),Map.entry("level","Уровень"),
            Map.entry("runs","Запуски"),Map.entry("uniqueGraphs","Графы"),Map.entry("families","Семейства"),
            Map.entry("repeats","Повторы"),Map.entry("completed","Завершено"),Map.entry("meanMs","Среднее, мс"),
            Map.entry("medianMs","Медиана, мс"),Map.entry("meanT","Переводы"),Map.entry("meanQuality","Качество, %"),
            Map.entry("timeoutShare","Доля тайм-аутов"),Map.entry("feature","Признак"),Map.entry("value","Значение"),
            Map.entry("stop","Остановка"),Map.entry("valid","Допустимо"),Map.entry("proof","Доказательство"),
            Map.entry("quality","Качество, %"),Map.entry("contrast","Сравнение"),Map.entry("effect","Эффект"),
            Map.entry("metric","Метрика"),Map.entry("verdict","Оценка"),Map.entry("split","Выборка"));
    static void rows(JTable t,String[] names,List<Object[]> data){
        names=Arrays.stream(names).map(k->labels.getOrDefault(k,k)).toArray(String[]::new);
        t.setModel(new DefaultTableModel(data.toArray(Object[][]::new),names));
        t.setAutoResizeMode(names.length>6?JTable.AUTO_RESIZE_OFF:JTable.AUTO_RESIZE_ALL_COLUMNS);
        for(int i=0;i<names.length;i++)t.getColumnModel().getColumn(i).setPreferredWidth(names.length>6 && i==0?285:125);
    }
    static List<Object[]> debts(Data d){
        return d.debts().stream().map(e->new Object[]{d.ids().get(e.from()),d.ids().get(e.to()),BigDecimal.valueOf(e.cents(),2)}).toList();
    }
    static String[] parse(String line){return parse(line, ',');}
    private static String[] parse(String line,char delimiter){
        var fields=new ArrayList<String>();var s=new StringBuilder();boolean quote=false;
        for(int i=0;i<line.length();i++){
            char ch=line.charAt(i);
            if(ch=='"'){
                if(quote && i+1<line.length() && line.charAt(i+1)=='"'){s.append(ch);i++;}
                else quote=!quote;
            }else if(!quote && ch==delimiter){fields.add(s.toString());s.setLength(0);}
            else s.append(ch);
        }
        fields.add(s.toString());return fields.toArray(String[]::new);
    }
    static List<String[]> preview(Path p)throws IOException{
        try(var reader=Files.newBufferedReader(p)){return preview(reader);}
    }
    static List<String[]> catalog()throws IOException{
        try(var reader=Store.resource("catalog.csv")){return preview(reader);}
    }
    private static List<String[]> preview(BufferedReader reader)throws IOException{
        String header=reader.readLine();
        if(header==null)return List.of();
        if(header.startsWith("\uFEFF"))header=header.substring(1);
        char delimiter=header.startsWith("feature;")?';':',';
        var rows=new ArrayList<String[]>();
        rows.add(parse(header,delimiter));
        reader.lines().limit(5000).forEach(line->rows.add(parse(line,delimiter)));
        return rows;
    }
    static void filter(JTextField query,JTable t){
        query.getDocument().addDocumentListener(new DocumentListener(){
            public void changedUpdate(DocumentEvent e){update();}
            public void insertUpdate(DocumentEvent e){update();}
            public void removeUpdate(DocumentEvent e){update();}
            void update(){if(t.getRowSorter() instanceof TableRowSorter<?> s)
                s.setRowFilter(RowFilter.regexFilter("(?iu)"+java.util.regex.Pattern.quote(query.getText())));}
        });
    }
    static final class Graph extends JPanel {
        Data data;
        protected void paintComponent(Graphics graphics){
            super.paintComponent(graphics);
            var g=(Graphics2D)graphics;int w=getWidth(),h=getHeight();
            smooth(g);g.setColor(Color.WHITE);g.fillRect(0,0,w,h);
            if(data==null)return;
            var b=data.balances();int n=b.length;
            text(g,"Должник",14,24,14,colors.get("SA"));text(g,"Кредитор",115,24,14,colors.get("EXACT"));
            if(n>12 || data.debts().size()>24){
                text(g,"Распределение балансов  ·  участников",16,58,16,ink);
                int[] counts=new int[3];for(long v:b)counts[Long.compare(v,0)+1]++;
                for(int i=0;i<3;i++){
                    int y=90+i*(h-100)/3;
                    text(g,new String[]{"Должники","Нулевые","Кредиторы"}[i]+"  "+counts[i],16,y,15,ink);
                    g.setColor(new Color[]{colors.get("SA"),muted,colors.get("EXACT")}[i]);
                    g.fillRoundRect(16,y+12,(w-40)*counts[i]/n,22,6,6);
                }
                return;
            }
            int[] x=new int[n],y=new int[n];
            for(int i=0;i<n;i++){
                double angle=2*Math.PI*i/n-Math.PI/2;
                x[i]=(int)(w*.5+(w*.5-65)*Math.cos(angle));y[i]=(int)(h*.5+10+(h*.5-58)*Math.sin(angle));
            }
            var links=new LinkedHashMap<Integer,Long>();
            for(var e:data.debts())links.merge(e.from()*n+e.to(),e.cents(),Long::sum);
            for(var entry:links.entrySet()){
                int a=entry.getKey()/n,z=entry.getKey()%n;
                double angle=Math.atan2(y[z]-y[a],x[z]-x[a]),len=Math.hypot(x[z]-x[a],y[z]-y[a]);
                AffineTransform old=g.getTransform();g.translate(x[a],y[a]);g.rotate(angle);
                int end=(int)len-22;
                g.setColor(muted);g.setStroke(new BasicStroke(1.8f));g.drawLine(20,7,end,7);
                g.fillPolygon(new int[]{end,end-10,end-10},new int[]{7,2,12},3);
                g.setTransform(old);
                int tx=(int)((x[a]+x[z])/2-18-Math.sin(angle)*16),ty=(int)((y[a]+y[z])/2+5+Math.cos(angle)*16);
                g.setColor(Color.WHITE);g.fillRoundRect(tx-2,ty-14,57,18,6,6);
                text(g,BigDecimal.valueOf(entry.getValue(),2).toPlainString(),tx,ty,13,ink);
            }
            for(int i=0;i<n;i++){
                g.setColor(b[i]==0?muted:colors.get(b[i]>0?"EXACT":"SA"));g.fillOval(x[i]-21,y[i]-21,42,42);
                text(g,data.ids().get(i),x[i]-6,y[i]+6,17,Color.WHITE);
            }
        }
    }
    static final class History extends JPanel {
        Adapter.Trial trial;
        History(){setPreferredSize(new Dimension(200,110));}
        protected void paintComponent(Graphics graphics){
            super.paintComponent(graphics);var g=(Graphics2D)graphics;smooth(g);
            if(trial==null)return;
            var h=trial.history();text(g,"Лучший план · число переводов / мс",9,18,13,ink);
            if(h.isEmpty()){text(g,"История недоступна",9,46,14,muted);return;}
            int lastX=0,lastY=0;
            for(var p:h){
                int x=32+(int)((getWidth()-90)*((double)p.elapsedNanos()/Math.max(1L,trial.elapsed())));
                int y=36+(h.getFirst().transfers()-p.transfers())*35/Math.max(1,h.getFirst().transfers()-h.getLast().transfers());
                g.setColor(colors.get(trial.method().name()));
                if(lastX!=0){g.drawLine(lastX,lastY,x,lastY);g.drawLine(x,lastY,x,y);}
                g.fillOval(x-4,y-4,8,8);text(g,""+p.transfers(),x+4,y-2,12,ink);
                lastX=x;lastY=y;
            }
            text(g,"0",12,98,12,muted);text(g,Stats.fmt(trial.ms())+" мс",getWidth()-110,98,12,muted);
        }
    }
}
