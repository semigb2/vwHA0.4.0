package pl.vwha.app;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.Path;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.*;

public class VwAccessibility extends AccessibilityService {
    public static volatile VwAccessibility instance;
    @Override public void onServiceConnected(){instance=this;BridgeService.start(this);}
    @Override public void onAccessibilityEvent(AccessibilityEvent event){}
    @Override public void onInterrupt(){}
    @Override public void onDestroy(){instance=null;super.onDestroy();}

    public Document capture() throws Exception {
        AccessibilityNodeInfo root=getRootInActiveWindow();
        if(root==null)return null;
        Document doc=DocumentBuilderFactory.newInstance().newDocumentBuilder().newDocument();
        Element hierarchy=doc.createElement("hierarchy");doc.appendChild(hierarchy);
        append(doc,hierarchy,root,0,new int[]{0});return doc;
    }
    private void append(Document doc,Element parent,AccessibilityNodeInfo info,int depth,int[] count){
        if(info==null || depth>70 || ++count[0]>12000)return;
        Element node=doc.createElement("node");parent.appendChild(node);
        Rect r=new Rect();info.getBoundsInScreen(r);
        node.setAttribute("package",str(info.getPackageName()));
        node.setAttribute("resource-id",str(info.getViewIdResourceName()));
        node.setAttribute("text",info.isPassword()?"":str(info.getText()));
        node.setAttribute("content-desc",info.isPassword()?"":str(info.getContentDescription()));
        node.setAttribute("class",str(info.getClassName()));
        node.setAttribute("clickable",String.valueOf(info.isClickable()));
        node.setAttribute("enabled",String.valueOf(info.isEnabled()));
        node.setAttribute("checked",String.valueOf(info.isChecked()));
        node.setAttribute("visible",String.valueOf(info.isVisibleToUser()));
        node.setAttribute("bounds","["+Math.max(0,r.left)+","+Math.max(0,r.top)+"]["+Math.max(0,r.right)+","+Math.max(0,r.bottom)+"]");
        for(int i=0;i<info.getChildCount();i++)append(doc,node,info.getChild(i),depth+1,count);
    }
    private String str(Object value){return value==null?"":value.toString();}
    public boolean gesture(int x1,int y1,int x2,int y2,long duration) throws Exception {
        CountDownLatch done=new CountDownLatch(1);boolean[] success={false};
        new Handler(Looper.getMainLooper()).post(()->{
            Path path=new Path();path.moveTo(x1,y1);if(x1!=x2 || y1!=y2)path.lineTo(x2,y2);
            GestureDescription gesture=new GestureDescription.Builder().addStroke(new GestureDescription.StrokeDescription(path,0,Math.max(60,duration))).build();
            boolean accepted=dispatchGesture(gesture,new GestureResultCallback(){
                @Override public void onCompleted(GestureDescription g){success[0]=true;done.countDown();}
                @Override public void onCancelled(GestureDescription g){done.countDown();}
            },null);
            if(!accepted)done.countDown();
        });
        return done.await(duration+5000,TimeUnit.MILLISECONDS) && success[0];
    }
}
