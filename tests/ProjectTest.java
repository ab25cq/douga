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
        System.out.println("PASS: "+count+" checks");
    }
}
