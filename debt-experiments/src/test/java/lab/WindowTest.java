package lab;

import javax.swing.*;
import java.nio.file.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import java.util.List;

public class WindowTest {
    static DesktopApp app;
    static JFrame frame;
    public static void main(String[] args)throws Exception{
        var points=List.of(Store.read(Path.of(args[0],"points.json"),Report.Point[].class));
        var dir=Path.of("debt-experiments/build/screens");Files.createDirectories(dir);
        SwingUtilities.invokeAndWait(()->{
            app=new DesktopApp();
            if(!GraphicsEnvironment.isHeadless()){
                frame=new JFrame("FairSplit Experiments");frame.setContentPane(app);frame.setUndecorated(true);
                frame.setBounds(0,0,1366,768);frame.setVisible(true);
            }
        });
        try{
            for(int i=0;i<4;i++){
                int tab=i;
                await();
                SwingUtilities.invokeAndWait(()->{
                    if(tab==1)app.compare(true);
                    if(tab==3)app.display(Path.of(args[0]),points);
                    app.tabs.setSelectedIndex(tab);
                });
                await();
                for(int w:new int[]{1366,1920}){
                    int h=w==1366?768:1080;
                    SwingUtilities.invokeAndWait(()->{
                        if(frame!=null){frame.setSize(w,h);frame.validate();}
                        else{app.setSize(w,h);layout(app);}
                    });
                    Thread.sleep(350);
                    var image=new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB);
                    SwingUtilities.invokeAndWait(()->{var g=image.createGraphics();app.printAll(g);g.dispose();});
                    ImageIO.write(image,"png",dir.resolve(w+"-"+i+".png").toFile());
                }
            }
            System.out.println("Frame visible: "+(frame!=null)+" rows: "+app.trials.size());
        }finally{if(frame!=null)SwingUtilities.invokeAndWait(()->frame.dispose());}
    }
    static void layout(Container c){c.doLayout();for(Component child:c.getComponents())if(child instanceof Container p)layout(p);}
    static void await()throws Exception{
        for(int i=0;i<300;i++){
            boolean[] ready={false};SwingUtilities.invokeAndWait(()->ready[0]=!app.busy);
            if(ready[0])return;
            Thread.sleep(100);
        }
        throw new IllegalStateException("Swing timeout");
    }
}
