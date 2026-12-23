package lab;

import javax.swing.*;
import java.awt.*;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;
import java.util.function.*;
import java.math.BigDecimal;
import static lab.Charts.*;
import static lab.Views.*;
import static com.friney.settlement.Settlement.Method;

final class DesktopApp extends JPanel {
    static final Path ROOT=Path.of("debt-experiments"),RUNS=ROOT.resolve("runs");
    final JTabbedPane tabs=new JTabbedPane();
    final JLabel status=new JLabel("Готово"),info=new JLabel(),metric=new JLabel(),elapsed=new JLabel();
    final Graph graph=new Graph();
    final History history=new History();
    final JTable balances=table(),source=table(),target=table(),results=table(),raw=table();
    final JCheckBox calibration=new JCheckBox("Калибровка BNB");
    final JTextField seed=new JTextField("20261220",10),size=new JTextField("5",4),budget=new JTextField("100",6),
            algorithm=new JTextField("20261220",10),sizes=new JTextField("5,10,20",12),graphs=new JTextField("30",4),reps=new JTextField("1",3);
    final JComboBox<String> preset=new JComboBox<>(Config.names.values().toArray(String[]::new)),
            series=new JComboBox<>(new String[]{"pilot","bnb-dp","smoke","one-factor","interactions","random","ablation","sa-sensitivity","ilp-budget","published","full"}),
            files=new JComboBox<>(new String[]{"summary","runs","effects","matrix-ms","matrix-quality","comparison","features","history","catalog"}),
            factor=new JComboBox<>();
    final JTextArea log=new JTextArea(),settings=new JTextArea(12,42),details=new JTextArea(3,30);
    final List<JCheckBox> checks=new ArrayList<>();
    Config generator=Config.preset("demo"),options=new Config();
    List<Runner.Entry> trials=List.of();
    List<Report.Point> points=List.of();
    Path opened;
    volatile boolean cancel;
    boolean busy;
    long start;
    final JPanel plots=new JPanel(new GridLayout(1,2,8,0));
    static void open(){
        SwingUtilities.invokeLater(()->{
            UIManager.put("Label.foreground",ink);
            JFrame frame=new JFrame("FairSplit Experiments");frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
            var app=new DesktopApp();frame.setContentPane(app);
            var bounds=GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
            frame.setSize(Math.min(1520,bounds.width),Math.min(820,bounds.height));frame.setLocationRelativeTo(null);frame.setVisible(true);
        });
    }
    DesktopApp(){
        super(new BorderLayout(8,8));
        tabs.setFont(new Font("SansSerif",Font.BOLD,15));
        tabs.setBackground(Color.WHITE);
        for(JTable table:List.of(source,target,balances,raw,results)){
            table.setFont(new Font("SansSerif",Font.PLAIN,14));
            table.setRowHeight(30);
            table.setFillsViewportHeight(true);
            table.setForeground(ink);
            table.getTableHeader().setFont(new Font("SansSerif",Font.BOLD,13));
        }
        settings.setFont(new Font("Monospaced",Font.PLAIN,14));
        log.setFont(new Font("SansSerif",Font.PLAIN,14));
        log.setLineWrap(true);
        details.setFont(new Font("SansSerif",Font.PLAIN,14));
        setBackground(new Color(0xf1f5fa));setBorder(BorderFactory.createEmptyBorder(10,16,10,16));
        var title=new JLabel("FairSplit   /   Эксперименты");title.setFont(new Font("SansSerif",Font.BOLD,23));title.setForeground(Color.WHITE);
        var head=box(title,null,bar(button("Демо  ▶",()->compare(true)),button("Остановить",()->cancel=true)));
        head.setOpaque(true);head.setBackground(ink);head.setBorder(BorderFactory.createEmptyBorder(2,14,2,6));
        add(head,BorderLayout.NORTH);add(tabs);add(status,BorderLayout.SOUTH);
        tabs.addTab("  01    Генератор  ",generatorTab());tabs.addTab("  02    Сравнение  ",compareTab());
        tabs.addTab("  03    Серии  ",seriesTab());tabs.addTab("  04    Анализ  ",analysisTab());
        showData(Runner.generate(generator));readPreset();
    }
    static JPanel bar(Object... items){
        JPanel p=new JPanel(new FlowLayout(FlowLayout.LEFT,8,5));p.setOpaque(false);
        for(var o:items)p.add(o instanceof Component a?a:new JLabel(o.toString()));return p;
    }
    static JPanel box(Component middle,Component top,Component right){
        JPanel p=new JPanel(new BorderLayout(6,6));p.setBackground(new Color(0xf4f7fc));
        p.add(middle);if(top!=null)p.add(top,BorderLayout.NORTH);if(right!=null)p.add(right,BorderLayout.EAST);return p;
    }
    static JButton button(String text,Runnable action){
        JButton b=new JButton(text);b.setFocusPainted(false);b.setFont(new Font("SansSerif",Font.BOLD,13));b.setMargin(new Insets(6,10,6,10));b.setBackground(Color.WHITE);b.setForeground(ink);
        b.addActionListener(e->{try{action.run();}catch(Exception ex){error(ex);}});return b;
    }
    static void error(Throwable e){JOptionPane.showMessageDialog(null,e.getMessage(),"Не удалось выполнить",JOptionPane.ERROR_MESSAGE);}
    static JSplitPane split(int orientation,Component a,Component b,double weight){
        JSplitPane s=new JSplitPane(orientation,a,b);s.setResizeWeight(weight);s.setDividerSize(7);
        a.setMinimumSize(new Dimension(80,70));b.setMinimumSize(new Dimension(80,70));
        a.setPreferredSize(new Dimension(100,100));b.setPreferredSize(new Dimension(100,100));return s;
    }
    <T>void task(Callable<T> work,Consumer<T> show){
        if(busy){status.setText("Дождитесь завершения текущей задачи");return;}
        busy=true;cancel=false;start=System.nanoTime();status.setText("Выполняется…");
        var timer=new javax.swing.Timer(500,e->elapsed.setText((System.nanoTime()-start)/1000000000+" с"));timer.start();
        new SwingWorker<T,Void>(){
            protected T doInBackground()throws Exception{return work.call();}
            protected void done(){
                timer.stop();busy=false;status.setText(cancel?"Прервано":"Готово");
                try{show.accept(get());}catch(Exception e){status.setText("Ошибка");error(e.getCause()==null?e:e.getCause());}
            }
        }.execute();
    }
    Path choose(boolean directory,boolean save){
        var fc=new JFileChooser(RUNS.toFile());if(directory)fc.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        return (save?fc.showSaveDialog(this):fc.showOpenDialog(this))==JFileChooser.APPROVE_OPTION?fc.getSelectedFile().toPath():null;
    }
    Config edit(Config c,String title){
        var area=new JTextArea(Store.pretty.toJson(c),23,44);
        if(JOptionPane.showConfirmDialog(this,new JScrollPane(area),title,JOptionPane.OK_CANCEL_OPTION)!=0)return c;
        var v=Store.parse(area.getText(),Config.class);v.check();return v;
    }
    JPanel generatorTab(){
        var filter=new JTextField(10);filter(filter,balances);
        preset.addActionListener(e->{
            generator=Config.preset(new ArrayList<>(Config.names.keySet()).get(preset.getSelectedIndex()));
            size.setText(""+generator.sizes[0]);
        });
        var top=bar(preset,"n",size,"Seed",seed,button("Параметры",()->{
            generator=edit(generator,"Граф и суммы в копейках · n и seed на панели");
            size.setText(""+generator.sizes[0]);seed.setText(""+generator.seed);
        }),button("Создать",()->{
            var c=generator.copy();c.sizes=new int[]{Integer.parseInt(size.getText())};c.seed=Long.parseLong(seed.getText());
            task(()->Runner.generate(c),this::showData);
        }),button("Сохранить",()->{
            Path p=choose(false,true);Data d=graph.data;if(p!=null)task(()->{Store.save(p,d);return p;},v->status.setText(v.toString()));
        }),button("Загрузить",()->{Path p=choose(false,false);if(p!=null)task(()->Runner.load(p),d->{showData(d);preset.setSelectedItem(Config.names.get(d.requested().preset));generator=d.requested().copy();size.setText(""+d.ids().size());seed.setText(""+d.seed());});}));
        info.setFont(new Font("SansSerif",Font.BOLD,17));
        return box(split(1,box(graph,bar(info),null),box(new JScrollPane(balances),bar("Балансы   ·   фильтр",filter),null),.68),top,null);
    }
    void showData(Data d){
        graph.data=d;graph.repaint();long[] b=d.balances();
        List<Object[]> a=new ArrayList<>();for(int i=0;i<b.length;i++)a.add(new Object[]{d.ids().get(i),BigDecimal.valueOf(b[i],2)});
        rows(balances,new String[]{"Участник","Баланс, ₽"},a);
        info.setText(b.length+" участников     /     "+d.debts().size()+" долгов     /     seed "+d.seed());
        rows(source,new String[]{"От","Кому","Сумма, ₽"},debts(d));
        trials=List.of();results.setModel(new javax.swing.table.DefaultTableModel());target.setModel(new javax.swing.table.DefaultTableModel());
        details.setText("");history.trial=null;metric.setText("Выберите методы и запустите сравнение");
    }
    JPanel compareTab(){
        JPanel methods=bar();
        for(Method m:Method.values()){
            var cb=new JCheckBox(switch(m){case BNB->"Ветви и границы (BNB)";case DP->"Динамическое программирование (DP)";default->m.name();},true);cb.setActionCommand(m.name());cb.setForeground(colors.get(m.name()));checks.add(cb);methods.add(cb);
        }
        var top=box(bar("Лимит, мс",budget,"Seed",algorithm,calibration,
                button("Настройки",()->{
                    options.hybridCalibration=calibration.isSelected();
                    options=edit(options,"Методы · бюджет и seed на панели");
                    calibration.setSelected(options.hybridCalibration);
                }),button("Рассчитать",()->compare(false))),methods,null);
        metric.setFont(new Font("SansSerif",Font.BOLD,18));details.setLineWrap(true);details.setEditable(false);
        results.getSelectionModel().addListSelectionListener(e->{
            int i=results.getSelectedRow();if(i<0 || trials.isEmpty())return;
            var t=trials.get(results.convertRowIndexToModel(i)).result();
            rows(target,new String[]{"От","Кому","Перевод, ₽"},t.valid()?t.plan().stream().map(p->new Object[]{p.from(),p.to(),p.amount()}).toList():List.of());
            details.setText(t.state()+" · "+t.proof()+" · "+Objects.toString(t.solver(),"")+"   "+t.params()+"   seed="+t.seed()+"   "+t.budgetMs()+" мс  "+t.detail()+(t.diagnostics()==null?"":" · "+t.diagnostics()));details.setCaretPosition(0);
            history.trial=t;history.repaint();
        });
        var tables=split(1,box(new JScrollPane(source),bar("Исходные долги"),null),box(new JScrollPane(target),bar("Проверенный план"),null),.5);
        var right=box(new JScrollPane(results),bar(metric),null);right.add(new JScrollPane(details),BorderLayout.SOUTH);
        var p=box(split(1,tables,right,.48),top,null);p.add(history,BorderLayout.SOUTH);return p;
    }
    void compare(boolean demo){
        if(busy)return;
        Config c=demo?Config.preset("demo"):options.copy();
        if(demo){
            showData(Runner.generate(c));checks.forEach(cb->cb.setSelected(true));budget.setText("100");algorithm.setText(""+c.algorithmSeed);options=new Config();
        }
        Data d=graph.data;c.sizes=new int[]{d.ids().size()};c.graphs=c.repeats=1;
        c.methods=checks.stream().filter(AbstractButton::isSelected).map(cb->Method.valueOf(cb.getActionCommand())).toArray(Method[]::new);
        c.budgetMs=Long.parseLong(budget.getText());c.algorithmSeed=Long.parseLong(algorithm.getText());
        c.hybridCalibration=calibration.isSelected();
        tabs.setSelectedIndex(1);run(c,d,next(),false);
    }
    static Path next(){return RUNS.resolve("series-"+System.currentTimeMillis());}
    void readPreset(){
        String id=series.getSelectedItem().toString();
        task(()->Store.builtin(id),c->{
            sizes.setText(Arrays.toString(c.sizes).replace("[","").replace("]","").replace(" ",""));graphs.setText(""+c.graphs);reps.setText(""+c.repeats);
            settings.setText(Store.pretty.toJson(c));settings.setCaretPosition(0);
        });
    }
    JPanel seriesTab(){
        series.addActionListener(e->readPreset());log.setEditable(false);
        var top=bar(series,"Размеры",sizes,"Графов",graphs,"Повторы",reps,button("Старт",()->{
            var c=Store.parse(settings.getText(),Config.class);
            c.sizes=Arrays.stream(sizes.getText().split(",")).mapToInt(v->Integer.parseInt(v.trim())).toArray();
            c.graphs=Integer.parseInt(graphs.getText());c.repeats=Integer.parseInt(reps.getText());
            task(()->{var p=new Plan(c);return "Задач: "+p.total+"   "+p.estimate(ROOT.resolve("runs/pilot"));},estimate->{
                if(JOptionPane.showConfirmDialog(this,estimate,"Запуск",JOptionPane.OK_CANCEL_OPTION)==0)run(c,null,next(),false);
            });
        }),button("Продолжить",()->{Path p=choose(true,false);if(p!=null)run(null,null,p,true);}),button("Открыть",this::load),elapsed);
        return box(split(1,box(new JScrollPane(settings),bar("Параметры JSON · сетка factors · размеры и повторы на панели"),null),
                box(new JScrollPane(log),bar("Прогресс и диагностика"),null),.46),top,null);
    }
    void run(Config c,Data data,Path p,boolean resume){
        if(busy)return;log.setText(p+"\n");
        List<Runner.Entry> one=new ArrayList<>();
        task(()->{
            var runner=new Runner(p,resume?Runner.config(p):c,()->cancel,msg->SwingUtilities.invokeLater(()->{log.append(msg+"\n");log.setCaretPosition(log.getDocument().getLength());status.setText(msg);}));
            if(!runner.execute(resume,data))return null;
            var report=new Report(p,p);report.generate();
            if(data!=null)runner.scan(one::addAll);
            return report.points;
        },ps->{
            if(ps==null){status.setText("Остановлено · продолжить из "+p);return;}
            display(p,ps);status.setText("Сохранено · "+p);
            if(data==null){tabs.setSelectedIndex(3);return;}
            trials=one;
            rows(results,new String[]{"Метод","Переводы","мс","Остановка","Валиден","Оптимум"},one.stream().map(e->{
                var t=e.result();return new Object[]{t.method(),t.count(),Stats.fmt(t.ms()),switch(t.stop()){case "COMPLETED"->"Готово";case "ITERATIONS"->"Итерации";case "TIME_LIMIT"->"Лимит";default->t.stop();},t.valid()?"Да":"Нет",t.proven()?"Доказан":"Не доказан"};
            }).toList());
            metric.setText(one.stream().map(e->e.result().method()+"  "+Objects.toString(e.result().count(),"—")).collect(java.util.stream.Collectors.joining("     ")));
            if(!one.isEmpty())results.setRowSelectionInterval(0,0);
        });
    }
    List<Report.Point> filtered(){return points.stream().filter(p->p.key().factor().equals(factor.getSelectedItem())).toList();}
    JPanel analysisTab(){
        for(boolean quality:new boolean[]{false,true})plots.add(new JPanel(){
            protected void paintComponent(Graphics graphics){super.paintComponent(graphics);plot((Graphics2D)graphics,getWidth(),getHeight(),filtered(),quality);}
        });
        factor.addActionListener(e->plots.repaint());
        files.addActionListener(e->previewFile());
        var query=new JTextField(12);filter(query,raw);
        var top=bar(button("Открыть серию",this::load),"Фактор",factor,"Таблица",files,"Фильтр",query,button("PNG",()->{
            Path dir=choose(true,true);var list=filtered();
            if(dir!=null)task(()->{Charts.export(list,dir);return dir;},d->status.setText(d.toString()));
        }),"до 5000 строк");
        return box(split(0,plots,new JScrollPane(raw),.65),top,null);
    }
    void load(){
        Path p=choose(true,false);if(p!=null)task(()->List.of(Store.read(p.resolve("points.json"),Report.Point[].class)),list->{display(p,list);tabs.setSelectedIndex(3);});
    }
    void display(Path p,List<Report.Point> list){
        opened=p;points=list;factor.removeAllItems();list.stream().map(v->v.key().factor()).distinct().forEach(factor::addItem);
        previewFile();
    }
    void previewFile(){
        String name=(String)files.getSelectedItem();
        boolean catalog="catalog".equals(name);
        if(!catalog && opened==null)return;
        Path path=catalog?null:opened.resolve(name+".csv");
        task(()->catalog?Views.catalog():preview(path),a->rows(raw,a.getFirst(),new ArrayList<Object[]>(a.subList(1,a.size()))));
    }
}
