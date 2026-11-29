package com.ab25cq.douga;

/** Host-side contract checks for editor times, timed masks and rotated video coordinates. */
public final class ProjectTest {
    private static int count;
    private static void check(boolean value,String message){count++;if(!value)throw new AssertionError(message);}
    public static void main(String[] args){
        check(Project.parseTime("1.234")==1234,"fractional seconds");
        check(Project.parseTime("02:03.456")==123456,"minutes and seconds");
        check(Project.parseTime("01:02:03.004")==3723004,"hours");
        check(Project.parseTime("  0.001  ")==1,"whitespace");
        for(long t:new long[]{0,1,999,1000,59999,60000,3600000,Integer.MAX_VALUE})check(Project.parseTime(Project.time(t))==t,"display round trip "+t);
        for(String s:new String[]{"","NaN","Infinity","-1","-1:61","0:60","1:","1:2:3:4","abc","2147484"}){
            boolean rejected=false;try{Project.parseTime(s);}catch(IllegalArgumentException e){rejected=true;}check(rejected,"reject invalid time "+s);
        }
        Project.Layer mask=new Project.Layer();mask.kind="solid";mask.start=1200;mask.end=2500;
        check(!mask.activeAt(1199),"mask hidden before start");check(mask.activeAt(1200),"mask covers first included timestamp");check(mask.activeAt(2499),"mask covers last included timestamp");check(!mask.activeAt(2500),"end is exclusive");
        Project p=new Project();p.width=1920;p.height=1080;
        check(Math.abs(p.aspect()-16f/9)<.00001,"landscape aspect");p.sourceRotation=90;check(Math.abs(p.aspect()-9f/16)<.00001,"portrait source aspect");p.rotation=90;check(Math.abs(p.aspect()-16f/9)<.00001,"combined rotation");p.rotation=180;check(Math.abs(p.aspect()-9f/16)<.00001,"270 degree aspect");
        Project coordinates=new Project();coordinates.width=1920;coordinates.height=1080;Project.Layer caption=new Project.Layer();
        coordinates.setLayerPosition(caption,480,810);check(caption.x==.25f&&caption.y==.75f,"horizontal and vertical pixels are independent");
        coordinates.setLayerPosition(caption,0,0);check(caption.x==0&&caption.y==0,"top-left origin");
        coordinates.setLayerPosition(caption,1920,1080);check(caption.x==1&&caption.y==1,"caption accepts edge anchors");
        coordinates.sourceRotation=90;check(coordinates.displayWidth()==1080&&coordinates.displayHeight()==1920,"portrait pixel dimensions");
        coordinates.setLayerPosition(caption,270,1440);check(caption.x==.25f&&caption.y==.75f,"portrait positions use displayed axes");
        coordinates.rotation=90;check(coordinates.displayWidth()==1920&&coordinates.displayHeight()==1080,"user rotation changes pixel dimensions");
        Project.Layer cover=new Project.Layer();cover.kind="solid";cover.w=.25f;cover.h=.25f;
        coordinates.setLayerPosition(cover,1440,810);check(cover.x==.75f&&cover.y==.75f,"mask can touch right and bottom edge");
        for(float[] invalid:new float[][]{{-1,0},{0,-1},{1921,0},{0,1081},{Float.NaN,0},{0,Float.POSITIVE_INFINITY},{1441,810},{1440,811}}){
            float oldX=cover.x,oldY=cover.y;boolean rejected=false;try{coordinates.setLayerPosition(cover,invalid[0],invalid[1]);}catch(IllegalArgumentException e){rejected=true;}
            check(rejected,"invalid or out-of-frame mask rejected");check(cover.x==oldX&&cover.y==oldY,"invalid input preserves previous position");
        }
        System.out.println("PASS: "+count+" checks");
    }
}
