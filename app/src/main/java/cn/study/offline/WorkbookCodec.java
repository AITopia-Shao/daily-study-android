package cn.study.offline;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.*;
import java.util.zip.*;
import javax.xml.parsers.*;
import javax.xml.transform.*;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import org.w3c.dom.*;
import org.xml.sax.InputSource;

/** Strict, offline adapter for the study plan workbook, not a general Excel editing library. */
public final class WorkbookCodec {
    private static final String NS="http://schemas.openxmlformats.org/spreadsheetml/2006/main";
    private static final String OD="http://schemas.openxmlformats.org/officeDocument/2006/relationships";
    private static final String PKG="http://schemas.openxmlformats.org/package/2006/relationships";
    private static final String CT="http://schemas.openxmlformats.org/package/2006/content-types";
    public static final String NODE_STATE_SHEET="App场次记录";
    public static final String ARCHIVE_SHEET="App归档记录";
    private static final String[] TASK_HEADER={"日期","学科","阶段","教材与题号","训练内容","分钟","任务 ID","时位 ID","分支","条件","当前有效","状态","笔记","完成分钟","资料链接"};
    private static final String[] NODE_HEADER={"日期","节点","安排","日期属性"};
    private static final String[] RESULT_HEADER={"项目","当前结果","触发依据","影响范围"};
    private static final String[] DATED_HEADER={"场次 ID","项目","节点","日期","结果"};
    private static final String[] ARCHIVE_HEADER={"任务 ID","状态","笔记"};
    public static final List<String> GATES=Collections.unmodifiableList(Arrays.asList("蓝桥","CMC","六级","雅思"));
    public static final List<String> SUBJECTS=Collections.unmodifiableList(Arrays.asList("数学","算法","408","英语","AI科研","Anki","周复盘"));
    private static final String[][] SITTINGS={{"蓝桥省赛","蓝桥国赛"},{"CMC初赛","CMC决赛"},{"英语六级","六级续考"},{"雅思笔试","雅思续考"}};
    private static final int MAX_FILE=16*1024*1024, MAX_INFLATED=64*1024*1024, MAX_ROWS=18000;
    private static final LocalDate MIN_DATE=LocalDate.of(2000,1,1), MAX_DATE=LocalDate.of(2100,12,31);
    public static final class Record {
        public final String status,note;
        public Record(String status,String note){this.status=status;this.note=note==null?"":note;}
    }
    public static final class Task {
        final int row;
        public final String id,slot,date,subject,stage,source,action,gate,when,url;
        public final int minutes;
        public final Record record;
        Task(int row,String[] a,String date,int minutes,Record record) {
            this.row=row;this.date=date;this.minutes=minutes;this.record=record;
            subject=a[1];stage=a[2];source=a[3];action=a[4];id=a[6];slot=a[7];gate=a[8];when=a[9];url=a[14];
        }
        public boolean active(Map<String,String> results){return gate.isEmpty()||when.equals(results.get(gate));}
    }
    public static final class Node {
        public final String id,gate,name,date,description,dateKind;
        public final boolean primary;
        Node(String id,String gate,String name,String date,String description,String dateKind,boolean primary){
            this.id=id;this.gate=gate;this.name=name;this.date=date;this.description=description;this.dateKind=dateKind;this.primary=primary;
        }
    }
    public static final class Workbook {
        final byte[] original;
        final boolean date1904;
        public final List<Task> tasks;
        public final List<Node> nodes;
        public final Map<String,String> legacyResults, datedResults;
        public final Map<String,Record> records,archivedRecords;
        public final List<String> sheets,dates;
        public final List<List<String>> history;
        Workbook(byte[] original,boolean date1904,List<Task> tasks,List<Node> nodes,Map<String,String> legacy,
                Map<String,String> dated,List<String> sheets,List<String> dates,List<List<String>> history,Map<String,Record> archived) {
            this.original=original;this.date1904=date1904;
            this.tasks=Collections.unmodifiableList(tasks);this.nodes=Collections.unmodifiableList(nodes);
            legacyResults=Collections.unmodifiableMap(legacy);datedResults=Collections.unmodifiableMap(dated);
            LinkedHashMap<String,Record> rr=new LinkedHashMap<>();for(Task t:tasks)rr.put(t.id,t.record);
            records=Collections.unmodifiableMap(rr);archivedRecords=Collections.unmodifiableMap(archived);this.sheets=Collections.unmodifiableList(sheets);this.dates=Collections.unmodifiableList(dates);this.history=Collections.unmodifiableList(history);
        }
    }
    public static List<String> options(String gate) {
        return Arrays.asList("待定",("蓝桥".equals(gate)||"CMC".equals(gate))?"晋级":"通过",
                ("蓝桥".equals(gate)||"CMC".equals(gate))?"未晋级":"未通过");
    }
    private static IOException bad(String message){return new IOException(message);}
    private static LinkedHashMap<String,byte[]> unzip(byte[] bytes) throws IOException {
        if(bytes==null || bytes.length<4 || bytes.length>MAX_FILE || bytes[0]!='P'||bytes[1]!='K')throw bad("请选择不超过 16 MB 的 .xlsx 工作簿");
        LinkedHashMap<String,byte[]> out=new LinkedHashMap<>(); int total=0;
        try(ZipInputStream z=new ZipInputStream(new ByteArrayInputStream(bytes))) {
            for(ZipEntry e;(e=z.getNextEntry())!=null;){
                String name=e.getName(); if(e.isDirectory())continue;
                if(name.isEmpty()||name.startsWith("/")||name.contains("\\")||Arrays.asList(name.split("/")).contains("..")||out.containsKey(name)||out.size()>=350)throw bad("Excel 压缩包含异常条目");
                if(name.toLowerCase(Locale.ROOT).endsWith("vbaproject.bin"))throw bad("不接受含宏的工作簿");
                ByteArrayOutputStream b=new ByteArrayOutputStream();byte[] x=new byte[8192];
                for(int n;(n=z.read(x))!=-1;){total+=n;if(total>MAX_INFLATED)throw bad("Excel 解压后超过 64 MB");b.write(x,0,n);}
                out.put(name,b.toByteArray());z.closeEntry();
            }
        }
        return out;
    }
    private static byte[] zip(LinkedHashMap<String,byte[]> parts) throws IOException{
        ByteArrayOutputStream b=new ByteArrayOutputStream();
        try(ZipOutputStream z=new ZipOutputStream(b)){for(Map.Entry<String,byte[]> p:parts.entrySet()){
            ZipEntry e=new ZipEntry(p.getKey());e.setTime(0L);z.putNextEntry(e);z.write(p.getValue());z.closeEntry();}}
        if(b.size()>MAX_FILE)throw bad("导出工作簿超过 16 MB");return b.toByteArray();
    }
    private static Document xml(byte[] data) throws IOException {
        if(data==null)throw bad("Excel 缺少所需的内部文件");
        try {
            // Reject DTDs even on Android parsers that do not expose every JAXP feature.
            String probe=new String(data,StandardCharsets.ISO_8859_1).replace("\u0000","");
            if(probe.contains("<!DOCTYPE")||probe.contains("<!ENTITY"))throw bad("不接受带外部实体定义的 Excel");
            DocumentBuilderFactory f=DocumentBuilderFactory.newInstance();f.setNamespaceAware(true);
            try{f.setFeature("http://apache.org/xml/features/disallow-doctype-decl",true);}catch(ParserConfigurationException ignored){}
            try{f.setFeature("http://xml.org/sax/features/external-general-entities",false);}catch(ParserConfigurationException ignored){}
            try{f.setFeature("http://xml.org/sax/features/external-parameter-entities",false);}catch(ParserConfigurationException ignored){}
            f.setExpandEntityReferences(false);
            DocumentBuilder b=f.newDocumentBuilder();
            b.setEntityResolver((pub,sys)->new InputSource(new StringReader("")));
            return b.parse(new ByteArrayInputStream(data));
        }catch(IOException e){throw e;}catch(Exception e){throw new IOException("Excel 内部 XML 无法解析",e);}
    }
    private static byte[] bytes(Document d)throws IOException{
        try{Transformer t=TransformerFactory.newInstance().newTransformer();t.setOutputProperty(OutputKeys.ENCODING,"UTF-8");t.setOutputProperty(OutputKeys.OMIT_XML_DECLARATION,"no");
            ByteArrayOutputStream b=new ByteArrayOutputStream();t.transform(new DOMSource(d),new StreamResult(b));return b.toByteArray();
        }catch(TransformerException e){throw new IOException("Excel 写入失败",e);}
    }
    private static List<Element> children(Element p,String tag){
        ArrayList<Element> result=new ArrayList<>();if(p!=null)for(org.w3c.dom.Node c=p.getFirstChild();c!=null;c=c.getNextSibling()){
            if(c instanceof Element && tag.equals(c.getLocalName()))result.add((Element)c);}
        return result;
    }
    private static Element child(Element p,String tag){if(p!=null)for(org.w3c.dom.Node c=p.getFirstChild();c!=null;c=c.getNextSibling())
        if(c instanceof Element && tag.equals(c.getLocalName()))return (Element)c;return null;}
    private static String txt(Element t){return t==null?"":t.getTextContent();}
    private static Element add(Element p,String ns,String tag){Element x=p.getOwnerDocument().createElementNS(ns,tag);p.appendChild(x);return x;}
    private static String rich(Element p){StringBuilder s=new StringBuilder();for(Element e:children(p,"t"))s.append(txt(e));for(Element r:children(p,"r"))s.append(txt(child(r,"t")));return s.toString();}
    private static String col(String ref){int i=0;while(i<ref.length()&&ref.charAt(i)>='A'&&ref.charAt(i)<='Z')i++;return ref.substring(0,i);}
    private static int rowNum(Element row)throws IOException{try{return Integer.parseInt(row.getAttribute("r"));}catch(NumberFormatException e){throw bad("工作表缺少行号");}}
    private static List<Element> rows(Document d){return children(child(d.getDocumentElement(),"sheetData"),"row");}
    private static Map<String,Element> cells(Element row){LinkedHashMap<String,Element> c=new LinkedHashMap<>();for(Element x:children(row,"c"))c.put(col(x.getAttribute("r")),x);return c;}
    private static final class Package {
        final LinkedHashMap<String,byte[]> parts;final Document book,rels;
        final LinkedHashMap<String,String> sheets=new LinkedHashMap<>();
        final List<String> shared=new ArrayList<>();
        final boolean date1904;
        Package(byte[] original)throws IOException{
            parts=unzip(original);book=xml(parts.get("xl/workbook.xml"));rels=xml(parts.get("xl/_rels/workbook.xml.rels"));
            if(!NS.equals(book.getDocumentElement().getNamespaceURI()))throw bad("只支持标准 .xlsx 工作簿");
            Element wp=child(book.getDocumentElement(),"workbookPr");
            date1904=wp!=null&&Arrays.asList("true","1").contains(wp.getAttribute("date1904"));
            Map<String,String> targets=new LinkedHashMap<>();
            for(Element e:children(rels.getDocumentElement(),"Relationship")){
                String type=e.getAttribute("Type"),raw=e.getAttribute("Target");
                if("External".equals(e.getAttribute("TargetMode")))continue;
                String path=raw.startsWith("/")?raw.substring(1):"xl/"+raw;
                if(type.endsWith("/sharedStrings")){
                    for(Element s:children(xml(parts.get(path)).getDocumentElement(),"si"))shared.add(unescapeXlsx(rich(s)));
                }
                if(type.endsWith("/worksheet")){
                    if(!parts.containsKey(path)||!path.startsWith("xl/worksheets/"))throw bad("Excel 工作表路径无效");
                    targets.put(e.getAttribute("Id"),path);
                }
            }
            for(Element s:children(child(book.getDocumentElement(),"sheets"),"sheet")){
                String name=s.getAttribute("name"),target=targets.get(s.getAttributeNS(OD,"id"));
                if(target!=null){ if(sheets.containsKey(name))throw bad("工作表名重复："+name);sheets.put(name,target); }
            }
        }
        Document sheet(String name)throws IOException{String path=sheets.get(name);if(path==null)throw bad("缺少工作表「"+name+"」");return xml(parts.get(path));}
        String value(Element x)throws IOException{
            if(x==null)return "";
            String t=x.getAttribute("t"), v=txt(child(x,"v"));
            if("inlineStr".equals(t))return unescapeXlsx(rich(child(x,"is")));
            if("s".equals(t)){try{return shared.get(Integer.parseInt(v));}catch(RuntimeException e){throw bad("Excel 字符串索引无效："+x.getAttribute("r"));}}
            if("e".equals(t))throw bad("Excel 有错误单元格："+x.getAttribute("r"));
            return "str".equals(t)?unescapeXlsx(v):v;
        }
        String input(Element x,String what)throws IOException{
            if(child(x,"f")!=null)throw bad(what+"不能用公式");return value(x);
        }
    }
    private static void checkHeader(Package p, Document d,String[] h,String title)throws IOException{
        for(Element row:rows(d))if(rowNum(row)==2){
            Map<String,Element> c=cells(row);for(int i=0;i<h.length;i++)if(!h[i].equals(p.value(c.get(String.valueOf((char)('A'+i)))).trim()))
                throw bad("「"+title+"」第 2 行应含固定表头："+String.join("、",h));
            return;
        }
        throw bad("「"+title+"」缺少第 2 行表头");
    }
    private static String date(String value,boolean d1904,String cell)throws IOException{
        String s=value.trim();
        try{
            LocalDate d;
            if(s.matches("[0-9]+(\\.0+)?")){
                long day=Long.parseLong(s.split("\\.")[0]);
                d=LocalDate.of(d1904?1904:1899,d1904?1:12,d1904?1:30).plusDays(day);
            } else if(s.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}(T00:00:00(\\.0+)?)?"))d=LocalDate.parse(s.substring(0,10));
            else throw new IllegalArgumentException("format");
            if(d.isBefore(MIN_DATE)||d.isAfter(MAX_DATE))throw new IllegalArgumentException("range");
            return d.toString();
        }catch(RuntimeException e){throw bad(cell+" 日期需为 Excel 日期或 YYYY-MM-DD（2000–2100）");}
    }
    private static String id(String val,String field)throws IOException{
        if(!val.matches("[A-Za-z0-9][A-Za-z0-9_.:-]{0,95}"))throw bad(field+"须用 1–96 个 ASCII 字符（字母、数字、_ . : -）");
        return val;
    }
    private static String status(String s,String where)throws IOException{
        if(s.isEmpty())return "未开始";
        if(!Arrays.asList("未开始","进行中","已完成").contains(s))throw bad(where+"状态只能是未开始、进行中或已完成");
        return s;
    }
    private static void note(String s,String where)throws IOException{
        if(s.length()>32767)throw bad(where+"笔记超过 Excel 单元格 32767 字符限制");
        for(int i=0;i<s.length();){int cp=s.codePointAt(i);
            if(cp<32&&cp!=9&&cp!=10&&cp!=13||cp==0xfffe||cp==0xffff||(cp>=0xd800&&cp<=0xdfff))throw bad(where+"笔记含 Excel 不支持的控制字符");
            i+=Character.charCount(cp);}
    }
    private static int minutes(String s,String where)throws IOException{
        try { if(!s.matches("[0-9]+(\\.0+)?"))throw new NumberFormatException();
            int n=Integer.parseInt(s.split("\\.")[0]);if(n<0||n>1440)throw new NumberFormatException();return n;
        }catch(NumberFormatException e){throw bad(where+"分钟必须是 0–1440 的整数");}
    }
    private static final String LEDGER="任务登记", TOGGLES="结果开关", MILESTONES="节点";
    private static final String[] NKEY={"lanqiao","cmc","cet6","ielts"};
    public static Workbook read(byte[] xlsx)throws IOException{
        Package p=new Package(xlsx);
        for(String s:Arrays.asList("使用说明","进度矩阵",TOGGLES,"每日索引",LEDGER,"周预算",MILESTONES,"算法原题记录","408教材索引"))
            if(!p.sheets.containsKey(s))throw bad("缺少原模板工作表「"+s+"」");
        for(String s:SUBJECTS)if(!p.sheets.containsKey(s))throw bad("缺少原模板工作表「"+s+"」");
        Document ledger=p.sheet(LEDGER), result=p.sheet(TOGGLES), milestones=p.sheet(MILESTONES);
        checkHeader(p,ledger,TASK_HEADER,LEDGER);checkHeader(p,result,RESULT_HEADER,TOGGLES);checkHeader(p,milestones,NODE_HEADER,MILESTONES);
        List<Task> tasks=new ArrayList<>(); Map<String,List<Task>> grouped=new HashMap<>(); Set<String> ids=new HashSet<>();
        for(Element row:rows(ledger)){
            int rn=rowNum(row);if(rn<3)continue;
            if(rn>MAX_ROWS+2)throw bad("任务登记最多 18000 行，删除多余空行");
            Map<String,Element> c=cells(row); String[] a=new String[15];boolean hasData=false;
            for(int i=0;i<a.length;i++){
                if(i==10||i==13){a[i]="";continue;}
                a[i]=p.input(c.get(String.valueOf((char)('A'+i))),LEDGER+" 第 "+rn+" 行");
                if(!a[i].isEmpty())hasData=true;
            }
            if(!hasData)continue;
            String where="任务登记第 "+rn+" 行：";
            for(int i:new int[]{0,1,2,5,6,7,8,9,11,14})a[i]=a[i].trim();
            if(!SUBJECTS.contains(a[1]))throw bad(where+"未知学科 "+a[1]);
            if(a[2].isEmpty())throw bad(where+"阶段不能为空");
            if(a[3].isEmpty()&&a[4].isEmpty())throw bad(where+"教材与题号、训练内容至少填一项");
            if(!a[8].isEmpty()&&!GATES.contains(a[8]) || a[8].isEmpty()!=a[9].isEmpty() || (!a[8].isEmpty()&&!options(a[8]).contains(a[9])))throw bad(where+"分支或条件不合法");
            id(a[6],where+"任务 ID ");id(a[7],where+"时位 ID ");
            if(!ids.add(a[6]))throw bad(where+"重复任务 ID："+a[6]);
            note(a[12],where);
            Task t=new Task(rn,a,date(a[0],p.date1904,where),minutes(a[5],where),new Record(status(a[11],where),a[12]));
            tasks.add(t);grouped.computeIfAbsent(t.slot,k->new ArrayList<>()).add(t);
        }
        if(tasks.isEmpty())throw bad("任务登记为空");
        for(Map.Entry<String,List<Task>> e:grouped.entrySet()){
            List<Task> g=e.getValue();Task first=g.get(0);
            if(first.gate.isEmpty()&&g.size()==1)continue;
            HashSet<String> conditions=new HashSet<>();
            for(Task x:g){
                if(first.gate.isEmpty()||!first.gate.equals(x.gate)||!first.date.equals(x.date)||first.minutes!=x.minutes||!conditions.add(x.when))
                    throw bad("同一时位的三种分支须同项目、同日、等分钟、条件不重复："+e.getKey());
            }
            if(g.size()!=3)throw bad("分支时位须含待定、正向和负向三条："+e.getKey());
        }
        // Keep the ledger's order within a day, but allow a spreadsheet editor to sort or move dates.
        tasks.sort(Comparator.comparing((Task t)->t.date).thenComparingInt(t->t.row));
        LinkedHashMap<String,String> legacy=new LinkedHashMap<>();
        for(Element row:rows(result)){
            if(rowNum(row)<3)continue;Map<String,Element> c=cells(row);String gate=p.input(c.get("A"),TOGGLES).trim();
            if(!GATES.contains(gate))continue;
            String value=p.input(c.get("B"),TOGGLES).trim();if(value.isEmpty())value="待定";
            if(!options(gate).contains(value)||legacy.put(gate,value)!=null)throw bad("「结果开关」项目重复或值无效："+gate);
        }
        if(legacy.size()!=GATES.size())throw bad("「结果开关」缺少蓝桥、CMC、六级或雅思");
        ArrayList<Node> nodes=new ArrayList<>();Set<String> nodeIds=new HashSet<>();Set<String> primary=new HashSet<>();Set<String> nodeLabels=new HashSet<>();
        for(Element row:rows(milestones)){
            int rn=rowNum(row);if(rn<3)continue; Map<String,Element> c=cells(row);
            String name=p.input(c.get("B"),MILESTONES).trim();String day=p.input(c.get("A"),MILESTONES).trim();
            if(name.isEmpty()&&day.isEmpty())continue;if(name.isEmpty()||day.isEmpty())throw bad("「节点」第 "+rn+" 行需要日期与名称");
            day=date(day,p.date1904,"节点第 "+rn+" 行");
            String desc=p.input(c.get("C"),MILESTONES), kind=p.input(c.get("D"),MILESTONES);
            String key=p.input(c.get("E"),MILESTONES).trim(), gate=p.input(c.get("F"),MILESTONES).trim(), role=p.input(c.get("G"),MILESTONES).trim();
            boolean isPrimary=false;
            if(key.isEmpty()&&gate.isEmpty()&&role.isEmpty()){
                for(int j=0;j<SITTINGS.length;j++)for(int k=0;k<2;k++)if(SITTINGS[j][k].equals(name)){
                    key=NKEY[j]+(k==0?":primary":":followup");gate=GATES.get(j);isPrimary=k==0;
                }
            }else{
                if(!GATES.contains(gate)||!Arrays.asList("首场","后续").contains(role))throw bad("「节点」第 "+rn+" 行的自定义场次需有场次 ID、项目及首场／后续");
                isPrimary=role.equals("首场");id(key,"节点第 "+rn+" 行场次 ID ");
            }
            if(!key.isEmpty()&&!nodeIds.add(key))throw bad("场次 ID 重复："+key);
            if(isPrimary&&!primary.add(gate))throw bad("同一项目只能有一个结果开关首场："+gate);
            if(!gate.isEmpty()&&!nodeLabels.add(gate+":"+day))throw bad("同一项目同日不可登记两个场次："+gate+" "+day);
            nodes.add(new Node(key,gate,name,day,desc,kind,isPrimary));
        }
        if(primary.size()!=GATES.size())throw bad("节点需为蓝桥、CMC、六级、雅思各提供一个首场");
        nodes.sort(Comparator.comparing((Node n)->n.date).thenComparing(n->n.name));
        for(Node n:nodes)if(!n.gate.isEmpty()&&!n.primary)for(Node m:nodes)
            if(m.primary&&m.gate.equals(n.gate)&&n.date.compareTo(m.date)<0)throw bad(n.name+" 不应早于同项目的首场");
        Map<String,String> dated=new LinkedHashMap<>();for(Node n:nodes)if(!n.id.isEmpty())dated.put(n.id,n.primary?legacy.get(n.gate):"待定");
        if(p.sheets.containsKey(NODE_STATE_SHEET)){
            Document d=p.sheet(NODE_STATE_SHEET);checkHeader(p,d,DATED_HEADER,NODE_STATE_SHEET);
            Set<String> seen=new HashSet<>();Map<String,Node> byId=new HashMap<>();for(Node n:nodes)if(!n.id.isEmpty())byId.put(n.id,n);
            for(Element row:rows(d)){
                if(rowNum(row)<3)continue;Map<String,Element> c=cells(row);
                String key=p.input(c.get("A"),NODE_STATE_SHEET).trim();
                if(key.isEmpty())continue;
                if(!seen.add(key))throw bad("「App场次记录」有重复场次 ID："+key);
                Node n=byId.get(key);if(n==null)continue; // retired nodes remain preserved when exporting.
                String val=p.input(c.get("E"),NODE_STATE_SHEET).trim();if(val.isEmpty())val="待定";
                if(!options(n.gate).contains(val))throw bad(n.name+" 的结果不合法");
                if(!n.primary)dated.put(key,val); // legacy B-column is authoritative for primary results.
            }
        }
        ArrayList<List<String>> history=new ArrayList<>();
        for(Element r:rows(p.sheet("算法原题记录"))){
            if(rowNum(r)<3)continue;Map<String,Element> c=cells(r);ArrayList<String> vals=new ArrayList<>();
            for(int i=0;i<13;i++)vals.add(p.value(c.get(String.valueOf((char)('A'+i)))));
            if(vals.stream().allMatch(String::isEmpty))continue;
            for(int i:new int[]{9,11})if(vals.get(i).matches("[0-9]{5}(\\.0+)?"))vals.set(i,date(vals.get(i),p.date1904,"算法原题记录"));
            history.add(Collections.unmodifiableList(vals));
        }
        LocalDate first=LocalDate.parse(tasks.get(0).date),last=LocalDate.parse(tasks.get(tasks.size()-1).date);
        // Preserve intentional empty weeks at the ends of the workbook's original daily range.
        for(Element row:rows(p.sheet("每日索引"))){
            if(rowNum(row)<3)continue;String val=p.value(cells(row).get("A")).trim();if(val.isEmpty())continue;
            LocalDate dt=LocalDate.parse(date(val,p.date1904,"每日索引"));
            if(dt.isBefore(first))first=dt;if(dt.isAfter(last))last=dt;
        }
        if(last.toEpochDay()-first.toEpochDay()>4000)throw bad("计划日期总跨度超过 4001 天");
        ArrayList<String> dates=new ArrayList<>();for(LocalDate day=first;!day.isAfter(last);day=day.plusDays(1))dates.add(day.toString());
        Map<String,Record> archived=new LinkedHashMap<>();
        if(p.sheets.containsKey(ARCHIVE_SHEET)){
            Document arc=p.sheet(ARCHIVE_SHEET);checkHeader(p,arc,ARCHIVE_HEADER,ARCHIVE_SHEET);
            HashSet<String> seen=new HashSet<>();
            for(Element r:rows(arc)){
                int rn=rowNum(r);if(rn<3)continue;if(rn>MAX_ROWS+2)throw bad("归档记录超过 18000 行");
                Map<String,Element> c=cells(r);
                String key=p.input(c.get("A"),ARCHIVE_SHEET).trim();if(key.isEmpty())continue;
                id(key,ARCHIVE_SHEET+" 第 "+rn+" 行任务 ID ");
                if(!seen.add(key))throw bad("App归档记录有重复任务 ID："+key);
                String st=status(p.input(c.get("B"),ARCHIVE_SHEET).trim(),"归档 "+key+" ");
                String memo=p.input(c.get("C"),ARCHIVE_SHEET);note(memo,"归档 "+key+" ");
                if(!ids.contains(key))archived.put(key,new Record(st,memo));
            }
        }
        return new Workbook(xlsx.clone(),p.date1904,tasks,nodes,legacy,dated,new ArrayList<>(p.sheets.keySet()),dates,history,archived);
    }
    private static Element getCell(Element row,int rn,String col){
        for(Element c:children(row,"c")){
            String old=col(c.getAttribute("r"));if(old.equals(col))return c;
            if(old.length()>col.length() || old.length()==col.length()&&old.compareTo(col)>0){
                Element x=row.getOwnerDocument().createElementNS(NS,"c");x.setAttribute("r",col+rn);row.insertBefore(x,c);return x;
            }
        }
        Element c=add(row,NS,"c");c.setAttribute("r",col+rn);return c;
    }
    private static void erase(Element c){for(String key:Arrays.asList("f","v","is"))for(Element v:children(c,key))c.removeChild(v);c.removeAttribute("t");}
    private static void inline(Element c,String s){erase(c);if(s.isEmpty())return;
        c.setAttribute("t","inlineStr");Element t=add(add(c,NS,"is"),NS,"t");t.setAttributeNS("http://www.w3.org/XML/1998/namespace","xml:space","preserve");t.setTextContent(escapeXlsx(s));}
    private static String escapeXlsx(String s){return s.replaceAll("(?i)_x([0-9a-f]{4})_","_x005F_x$1_").replace("\r","_x000D_");}
    private static String unescapeXlsx(String s){
        java.util.regex.Matcher m=java.util.regex.Pattern.compile("(?i)_x([0-9a-f]{4})_").matcher(s);
        StringBuffer buf=new StringBuffer();while(m.find()){
            String replacement=String.valueOf((char)Integer.parseInt(m.group(1),16));
            m.appendReplacement(buf,java.util.regex.Matcher.quoteReplacement(replacement));
        }m.appendTail(buf);return buf.toString();
    }
    private static void number(Element c,Number n){erase(c);add(c,NS,"v").setTextContent(n.toString());}
    private static void formula(Element c,String f,Object cached){
        erase(c);if(cached instanceof String)c.setAttribute("t","str");
        add(c,NS,"f").setTextContent(f);
        add(c,NS,"v").setTextContent(cached instanceof String?escapeXlsx((String)cached):cached.toString());
    }
    private static long serial(String s,boolean mode){return LocalDate.parse(s).toEpochDay()-LocalDate.of(mode?1904:1899,mode?1:12,mode?1:30).toEpochDay();}
    private static Map<Integer,Element> rowIndex(Document d)throws IOException{
        Map<Integer,Element> m=new HashMap<>();for(Element r:rows(d))m.put(rowNum(r),r);return m;
    }
    private static void strip(Element e,String... tags){for(String tag:tags)for(Element c:children(e,tag))e.removeChild(c);}
    private static String Z(String s){return s==null?"":s;}
    private static void bounds(Document d,String col,int last) {
        Element el=child(d.getDocumentElement(),"dimension");if(el!=null)el.setAttribute("ref","A1:"+col+Math.max(last,2));
        el=child(d.getDocumentElement(),"autoFilter");if(el!=null){
            String ref=el.getAttribute("ref"),tail=ref.contains(":")?WorkbookCodec.col(ref.substring(ref.indexOf(':')+1)):col;
            el.setAttribute("ref","A2:"+(tail.isEmpty()?col:tail)+Math.max(last,2));}
    }
    private static final class View {
        final Document doc;final Element data;final ArrayList<Element> old=new ArrayList<>();
        View(Document d)throws IOException{
            doc=d;data=child(d.getDocumentElement(),"sheetData");if(data==null)throw bad("Excel 模板空白");
            for(Element e:rows(d))if(rowNum(e)>=3){old.add(e);data.removeChild(e);}
        }
        Element newRow(int n){
            Element e;
            if(!old.isEmpty()){
                e=(Element)old.get(Math.min(n-3,old.size()-1)).cloneNode(true);
                for(Element c:children(e,"c"))c.setAttribute("r",col(c.getAttribute("r"))+n);
                e.removeAttribute("spans");
                data.appendChild(e);
            } else e=add(data,NS,"row");
            e.setAttribute("r",Integer.toString(n));
            return e;
        }
    }
    private static final class Numbers {
        long full,done;
        void add(Task t,Record r){full+=t.minutes;if(r.status.equals("已完成"))done+=t.minutes;}
        double ratio(){return full==0?0:(double)done/full;}
    }
    public static byte[] export(Workbook source,Map<String,Record> edits,Map<String,String> resultEdits,Map<String,String> datedEdits)throws IOException{
        return export(source,edits,resultEdits,datedEdits,null);
    }
    public static byte[] export(Workbook source,Map<String,Record> edits,Map<String,String> resultEdits,Map<String,String> datedEdits,Map<String,Record> archivedEdits)throws IOException{
        if(source==null)throw bad("没有已导入的 Excel 计划");
        Package p=new Package(source.original);
        Map<String,Record> records=new LinkedHashMap<>(source.records);
        if(edits!=null)for(Map.Entry<String,Record> e:edits.entrySet()){
            if(!records.containsKey(e.getKey()))continue; // not present in this file; caller may retain it in local history.
            Record r=e.getValue();if(r==null||r.status==null)throw bad("任务记录缺少状态："+e.getKey());
            String st=status(r.status,e.getKey()+" ");note(r.note,e.getKey()+" ");records.put(e.getKey(),new Record(st,r.note));
        }
        Map<String,String> legacy=new LinkedHashMap<>(source.legacyResults),dated=new LinkedHashMap<>(source.datedResults);
        if(resultEdits!=null)for(Map.Entry<String,String> e:resultEdits.entrySet()){
            if(!legacy.containsKey(e.getKey())||!options(e.getKey()).contains(e.getValue()))throw bad("项目结果无效："+e.getKey());
            legacy.put(e.getKey(),e.getValue());
        }
        for(Node n:source.nodes)if(!n.id.isEmpty()){
            String val=datedEdits!=null?datedEdits.get(n.id):null;
            if(val!=null&&!options(n.gate).contains(val))throw bad(n.name+" 场次结果无效");
            if(n.primary){
                if(val!=null&&(resultEdits==null||!resultEdits.containsKey(n.gate)))legacy.put(n.gate,val);
                dated.put(n.id,legacy.get(n.gate));
            }else if(val!=null)dated.put(n.id,val);
        }
        Document d=p.sheet(TOGGLES);Map<String,Integer> gateRows=new HashMap<>();
        for(Element row:rows(d)){
            int rn=rowNum(row);if(rn<3)continue;String gate=p.value(cells(row).get("A")).trim();
            if(legacy.containsKey(gate)){inline(getCell(row,rn,"B"),legacy.get(gate));gateRows.put(gate,rn);}
        }
        p.parts.put(p.sheets.get(TOGGLES),bytes(d));
        d=p.sheet(LEDGER);Map<Integer,Element> rindex=rowIndex(d);
        Map<String,Numbers> byDate=new HashMap<>(), bySubject=new HashMap<>(),byWeek=new HashMap<>();
        Numbers grand=new Numbers();
        Map<String,List<Task>> slots=new LinkedHashMap<>();
        Map<String,Integer> firstRow=new HashMap<>();
        String ledgerDateStyle="";
        for(Task t:source.tasks){
            Element ref=cells(rindex.get(t.row)).get("A");
            if(ref!=null&&ref.hasAttribute("s")&&(ref.getAttribute("t").isEmpty()||ref.getAttribute("t").equals("n"))){
                ledgerDateStyle=ref.getAttribute("s");break;}
        }
        int end=2;
        for(Task t:source.tasks){
            int rn=t.row;end=Math.max(end,rn);Element r=rindex.get(rn);Record state=records.get(t.id);
            if(!Z(state.status).equals(t.record.status)||cells(r).get("L")==null)inline(getCell(r,rn,"L"),state.status);
            if(!state.note.equals(t.record.note))inline(getCell(r,rn,"M"),state.note);
            Element dateCell=getCell(r,rn,"A");
            String previousType=dateCell.getAttribute("t");
            number(dateCell,serial(t.date,p.date1904));
            if(!ledgerDateStyle.isEmpty()&&(!dateCell.hasAttribute("s")||!(previousType.isEmpty()||previousType.equals("n"))))
                dateCell.setAttribute("s",ledgerDateStyle);
            // Keep raw numeric storage interoperable with formulas even if the editor entered minutes as text.
            number(getCell(r,rn,"F"),t.minutes);
            boolean active=t.active(legacy);
            if(t.gate.isEmpty())number(getCell(r,rn,"K"),1);
            else formula(getCell(r,rn,"K"),"IF(结果开关!$B$"+gateRows.get(t.gate)+"=J"+rn+",1,0)",active?1:0);
            int done=active&&state.status.equals("已完成")?t.minutes:0;
            formula(getCell(r,rn,"N"),"IF(AND(K"+rn+"=1,L"+rn+"=\"已完成\"),F"+rn+",0)",done);
            slots.computeIfAbsent(t.slot,k->new ArrayList<>()).add(t);
            firstRow.merge(t.date,rn,Math::min);
            if(active){
                byDate.computeIfAbsent(t.date,k->new Numbers()).add(t,state);
                bySubject.computeIfAbsent(t.subject,k->new Numbers()).add(t,state);
                LocalDate day=LocalDate.parse(t.date);String mon=day.minusDays(day.getDayOfWeek().getValue()-1).toString();
                byWeek.computeIfAbsent(mon,k->new Numbers()).add(t,state);grand.add(t,state);
            }
        }
        bounds(d,"O",end);
        Element ledRoot=d.getDocumentElement();
        for(Element v:children(child(ledRoot,"dataValidations"),"dataValidation"))if(v.getAttribute("sqref").startsWith("L3"))v.setAttribute("sqref","L3:L"+end);
        for(Element v:children(ledRoot,"conditionalFormatting"))if(v.getAttribute("sqref").startsWith("K3"))v.setAttribute("sqref","K3:K"+end);
        p.parts.put(p.sheets.get(LEDGER),bytes(d));
        exportDerived(p,source,end,legacy,records,slots,firstRow,gateRows,byDate,bySubject,byWeek,grand);
        exportDated(p,source,dated);
        Map<String,Record> archive=new LinkedHashMap<>(source.archivedRecords);
        if(archivedEdits!=null)for(Map.Entry<String,Record> e:archivedEdits.entrySet()){
            if(records.containsKey(e.getKey()))continue;
            String id=id(e.getKey(),"归档任务 ID ");Record r=e.getValue();
            if(r==null||r.status==null)throw bad("归档任务记录缺少状态："+id);
            String st=status(r.status,"归档 "+id+" ");note(r.note,"归档 "+id+" ");
            archive.put(id,new Record(st,r.note));
        }
        if(archive.size()>MAX_ROWS)throw bad("归档记录超过 18000 行");
        if(!archive.isEmpty()||p.sheets.containsKey(ARCHIVE_SHEET))exportArchive(p,archive);
        // Amend only the built-in help lines that described the earlier, separate workbook/app workflow.
        Document help=p.sheet("使用说明");boolean changed=false;
        for(Element row:rows(help)){
            int rn=rowNum(row);if(rn<3)continue;
            Map<String,Element> c=cells(row);String key=p.value(c.get("A")), content=p.value(c.get("B"));
            if(key.equals("结果开关")&&content.contains("各自在本地设置")){
                inline(getCell(row,rn,"B"),"黄色结果格对应首场，影响分支。各场次结果见 App场次记录。App 中修改结果后，导出新的 Excel 才会生成更新后的文件。");
                changed=true;
            }else if(key.equals("任务登记")&&content.contains("无自动同步")){
                inline(getCell(row,rn,"B"),"编辑 A–J、O 修改计划，编辑 L/M 登记。只计算当前有效分支，保留所有分支记录。App 内打卡和笔记会写入导出的 Excel，不会覆盖先前的外部文件。");
                changed=true;
            }
        }
        if(changed)p.parts.put(p.sheets.get("使用说明"),bytes(help));
        Element calc=child(p.book.getDocumentElement(),"calcPr");
        if(calc==null)calc=add(p.book.getDocumentElement(),NS,"calcPr");
        calc.setAttribute("calcMode","auto");calc.setAttribute("fullCalcOnLoad","1");calc.setAttribute("forceFullCalc","1");
        p.parts.put("xl/workbook.xml",bytes(p.book));
        return zip(p.parts);
    }
    private static void exportDerived(Package p,Workbook src,int end,Map<String,String> legacy,Map<String,Record> records,
            Map<String,List<Task>> slots,Map<String,Integer> firstRow,Map<String,Integer> gateRows,
            Map<String,Numbers> byDate,Map<String,Numbers> bySubject,Map<String,Numbers> byWeek,Numbers grand)throws IOException{
        String rng="任务登记!", rF=rng+"F$3:F$"+end, rN=rng+"N$3:N$"+end, rB=rng+"B$3:B$"+end, rK=rng+"K$3:K$"+end, rA=rng+"A$3:A$"+end;
        Document dash=p.sheet("进度矩阵");
        for(Element r:rows(dash)){
            int n=rowNum(r);if(n<3)continue;String sub=p.value(cells(r).get("A"));
            Numbers nn=bySubject.getOrDefault(sub,new Numbers());
            if(sub.equals("合计")){
                nn=grand;formula(getCell(r,n,"B"),"SUM(B3:B"+(n-1)+")",nn.full/60.0);
                formula(getCell(r,n,"C"),"SUM(C3:C"+(n-1)+")",nn.done/60.0);
            }else if(SUBJECTS.contains(sub)){
                formula(getCell(r,n,"B"),"SUMIFS("+rF+","+rB+",A"+n+","+rK+",1)/60",nn.full/60.0);
                formula(getCell(r,n,"C"),"SUMIF("+rB+",A"+n+","+rN+")/60",nn.done/60.0);
            }else continue;
            formula(getCell(r,n,"D"),"IFERROR(C"+n+"/B"+n+",0)",nn.ratio());
        }
        p.parts.put(p.sheets.get("进度矩阵"),bytes(dash));
        Document daily=p.sheet("每日索引");View days=new View(daily);Element root=daily.getDocumentElement();
        Element links=child(root,"hyperlinks");if(links!=null)while(links.hasChildNodes())links.removeChild(links.getFirstChild());
        Map<String,List<String>> labels=new HashMap<>();
        for(Node m:src.nodes)labels.computeIfAbsent(m.date,k->new ArrayList<>()).add(m.name);
        int n=3;for(String date:src.dates){
            Numbers nn=byDate.getOrDefault(date,new Numbers());Element r=days.newRow(n);
            number(getCell(r,n,"A"),serial(date,p.date1904));
            formula(getCell(r,n,"B"),"SUMIFS("+rF+","+rA+",A"+n+","+rK+",1)",nn.full);
            formula(getCell(r,n,"C"),"SUMIF("+rA+",A"+n+","+rN+")",nn.done);
            formula(getCell(r,n,"D"),"IFERROR(C"+n+"/B"+n+",0)",nn.ratio());
            Integer entry=firstRow.get(date);
            inline(getCell(r,n,"E"),entry==null?"":"查看本日任务");
            if(entry!=null&&links!=null){
                Element link=add(links,NS,"hyperlink");link.setAttribute("ref","E"+n);
                link.setAttribute("location","'任务登记'!A"+entry);link.setAttribute("display","查看本日任务");
            }
            inline(getCell(r,n,"F"),String.join("、",labels.getOrDefault(date,Collections.emptyList())));
            n++;
        }
        if(links!=null&&!links.hasChildNodes())root.removeChild(links);
        bounds(daily,"F",n-1);
        for(Element fmt:children(root,"conditionalFormatting"))if(fmt.getAttribute("sqref").startsWith("D3"))fmt.setAttribute("sqref","D3:D"+(n-1));
        p.parts.put(p.sheets.get("每日索引"),bytes(daily));
        for(String sub:SUBJECTS){
            Document doc=p.sheet(sub);View sheet=new View(doc);int rn=3;
            for(List<Task> group:slots.values()){
                Task example=group.get(0), active=null;boolean theSubject=false;
                Map<String,Integer> pointers=new HashMap<>();
                for(Task q:group)if(q.subject.equals(sub)){
                    theSubject=true;if(q.active(legacy))active=q;
                    pointers.put(q.when,q.row);
                }
                if(!theSubject)continue;
                Element r=sheet.newRow(rn);number(getCell(r,rn,"A"),serial(example.date,p.date1904));
                if(example.gate.isEmpty())number(getCell(r,rn,"H"),example.row);
                else{
                    List<String> opts=options(example.gate);
                    String expr=Integer.toString(pointers.getOrDefault(opts.get(2),0));
                    for(int i=1;i>=0;i--)expr="IF(结果开关!$B$"+gateRows.get(example.gate)+"=\""+opts.get(i)+"\","+pointers.getOrDefault(opts.get(i),0)+","+expr+")";
                    formula(getCell(r,rn,"H"),expr,active==null?0:active.row);
                }
                String[] refs={"C","D","E","F","L"};
                Object[] values=active==null?new Object[]{"","","","",""}:new Object[]{active.stage,active.source,active.action,active.minutes,records.get(active.id).status};
                for(int i=0;i<refs.length;i++)formula(getCell(r,rn,String.valueOf((char)('B'+i))),
                    "IF(H"+rn+"=0,\"\",INDEX(任务登记!"+refs[i]+":"+refs[i]+",H"+rn+"))",values[i]);
                formula(getCell(r,rn,"G"),"IF(H"+rn+"=0,\"\",HYPERLINK(\"#任务登记!L\"&H"+rn+",\"登记／笔记\"))",active==null?"":"登记／笔记");
                rn++;
            }
            bounds(doc,"H",rn-1);
            p.parts.put(p.sheets.get(sub),bytes(doc));
        }
        Document week=p.sheet("周预算");
        Map<String,String> weeklyNotes=new HashMap<>();
        for(Element row:rows(week))if(rowNum(row)>=3){Map<String,Element> c=cells(row);String v=p.value(c.get("A"));if(!v.isEmpty())weeklyNotes.put(date(v,p.date1904,"周预算"),p.value(c.get("E")));}
        View weeks=new View(week);
        LinkedHashSet<String> monday=new LinkedHashSet<>();
        for(String x:src.dates){LocalDate day=LocalDate.parse(x);monday.add(day.minusDays(day.getDayOfWeek().getValue()-1).toString());}
        int wn=3;for(String mon:monday){
            Element r=weeks.newRow(wn);Numbers nn=byWeek.getOrDefault(mon,new Numbers());double h=nn.full/60.0;
            number(getCell(r,wn,"A"),serial(mon,p.date1904));
            formula(getCell(r,wn,"B"),"SUMIFS("+rF+","+rA+",\">=\"&A"+wn+","+rA+",\"<\"&(A"+wn+"+7),"+rK+",1)/60",h);
            inline(getCell(r,wn,"E"),weeklyNotes.getOrDefault(mon,""));
            wn++;
        }
        bounds(week,"E",wn-1);
        p.parts.put(p.sheets.get("周预算"),bytes(week));
        // Update the stable task-ledger entry links while preserving all 13 source-history columns and styles.
        // The history sheet itself is intentionally not rewritten: its internal link text is archival.
    }
    private static void exportDated(Package p,Workbook src,Map<String,String> dated)throws IOException{
        Document type=xml(p.parts.get("[Content_Types].xml"));
        for(Element r:children(p.rels.getDocumentElement(),"Relationship"))if(r.getAttribute("Type").endsWith("/calcChain")){
            String target=r.getAttribute("Target");String path=target.startsWith("/")?target.substring(1):"xl/"+target;
            p.parts.remove(path);p.rels.getDocumentElement().removeChild(r);
            for(Element t:children(type.getDocumentElement(),"Override"))if(t.getAttribute("PartName").equals("/"+path))type.getDocumentElement().removeChild(t);
        }
        String path=p.sheets.get(NODE_STATE_SHEET);Document doc;
        if(path!=null)doc=p.sheet(NODE_STATE_SHEET);
        else{
            doc=p.sheet(TOGGLES);Element rt=doc.getDocumentElement();
            strip(rt,"dataValidations","conditionalFormatting","autoFilter","hyperlinks","extLst","mergeCells","drawing","legacyDrawing");
            Element cols=child(rt,"cols");if(cols!=null){
                while(cols.hasChildNodes())cols.removeChild(cols.getFirstChild());
                int[] widths={23,14,24,16,17};
                for(int i=0;i<5;i++){Element col=add(cols,NS,"col");col.setAttribute("min",String.valueOf(i+1));col.setAttribute("max",String.valueOf(i+1));col.setAttribute("width",String.valueOf(widths[i]));col.setAttribute("customWidth","1");}
            }
            path="xl/worksheets/study-sittings.xml";for(int i=2;p.parts.containsKey(path);i++)path="xl/worksheets/study-sittings-"+i+".xml";
            Set<String> rids=new HashSet<>();
            for(Element e:children(p.rels.getDocumentElement(),"Relationship"))rids.add(e.getAttribute("Id"));
            int i=1;while(rids.contains("rId"+i))i++;String rid="rId"+i;
            Element rel=add(p.rels.getDocumentElement(),PKG,"Relationship");
            rel.setAttribute("Id",rid);rel.setAttribute("Type",OD+"/worksheet");rel.setAttribute("Target",path.substring(3));
            Element sheets=child(p.book.getDocumentElement(),"sheets");int highest=0;
            for(Element e:children(sheets,"sheet"))highest=Math.max(highest,Integer.parseInt(e.getAttribute("sheetId")));
            Element s=add(sheets,NS,"sheet");s.setAttribute("name",NODE_STATE_SHEET);s.setAttribute("sheetId",Integer.toString(highest+1));
            s.setAttributeNS(OD,"r:id",rid);
            Element o=add(type.getDocumentElement(),CT,"Override");o.setAttribute("PartName","/"+path);
            o.setAttribute("ContentType","application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml");
        }
        Map<String,List<String>> archival=new LinkedHashMap<>();
        if(p.sheets.containsKey(NODE_STATE_SHEET))for(Element r:rows(doc))if(rowNum(r)>=3){
            Map<String,Element> c=cells(r);String key=p.value(c.get("A"));
            if(!key.isEmpty()&&!dated.containsKey(key))archival.put(key,Arrays.asList(key,p.value(c.get("B")),p.value(c.get("C")),p.value(c.get("D")),p.value(c.get("E"))));
        }
        Map<Integer,Element> map=rowIndex(doc);
        inline(getCell(map.get(1),1,"A"),"逐日学习 · App 场次记录 v1");
        for(int i=0;i<DATED_HEADER.length;i++)inline(getCell(map.get(2),2,String.valueOf((char)('A'+i))),DATED_HEADER[i]);
        View v=new View(doc);int rn=3;
        for(Node node:src.nodes)if(!node.id.isEmpty()){
            Element r=v.newRow(rn);String[] fields={node.id,node.gate,node.name,node.date,dated.get(node.id)};
            for(int i=0;i<fields.length;i++)inline(getCell(r,rn,String.valueOf((char)('A'+i))),fields[i]);
            rn++;
        }
        for(List<String> history:archival.values()){
            Element r=v.newRow(rn);for(int i=0;i<history.size();i++)inline(getCell(r,rn,String.valueOf((char)('A'+i))),history.get(i));rn++;
        }
        bounds(doc,"E",rn-1);p.parts.put(path,bytes(doc));
        p.parts.put("xl/_rels/workbook.xml.rels",bytes(p.rels));p.parts.put("[Content_Types].xml",bytes(type));
    }
    private static void exportArchive(Package p,Map<String,Record> rows)throws IOException{
        String path=p.sheets.get(ARCHIVE_SHEET);Document doc;
        if(path!=null)doc=p.sheet(ARCHIVE_SHEET);
        else {
            doc=p.sheet(TOGGLES);Element rt=doc.getDocumentElement();
            strip(rt,"dataValidations","conditionalFormatting","autoFilter","hyperlinks","extLst","mergeCells","drawing","legacyDrawing");
            Element cols=child(rt,"cols");if(cols!=null){while(cols.hasChildNodes())cols.removeChild(cols.getFirstChild());int[] width={28,16,85};
                for(int i=0;i<3;i++){Element c=add(cols,NS,"col");c.setAttribute("min",Integer.toString(i+1));c.setAttribute("max",Integer.toString(i+1));
                    c.setAttribute("width",Integer.toString(width[i]));c.setAttribute("customWidth","1");}}
            path="xl/worksheets/study-archive.xml";for(int i=2;p.parts.containsKey(path);i++)path="xl/worksheets/study-archive-"+i+".xml";
            Set<String> ids=new HashSet<>();
            for(Element e:children(p.rels.getDocumentElement(),"Relationship"))ids.add(e.getAttribute("Id"));
            int i=1;while(ids.contains("rId"+i))i++;String rid="rId"+i;
            Element rel=add(p.rels.getDocumentElement(),PKG,"Relationship");rel.setAttribute("Id",rid);
            rel.setAttribute("Type",OD+"/worksheet");rel.setAttribute("Target",path.substring(3));
            Element sheets=child(p.book.getDocumentElement(),"sheets");int highest=0;
            for(Element e:children(sheets,"sheet"))highest=Math.max(highest,Integer.parseInt(e.getAttribute("sheetId")));
            Element sh=add(sheets,NS,"sheet");sh.setAttribute("name",ARCHIVE_SHEET);sh.setAttribute("sheetId",Integer.toString(highest+1));sh.setAttributeNS(OD,"r:id",rid);
            Document type=xml(p.parts.get("[Content_Types].xml"));
            Element o=add(type.getDocumentElement(),CT,"Override");o.setAttribute("PartName","/"+path);
            o.setAttribute("ContentType","application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml");
            p.parts.put("[Content_Types].xml",bytes(type));p.parts.put("xl/_rels/workbook.xml.rels",bytes(p.rels));
        }
        View view=new View(doc);Map<Integer,Element> r=rowIndex(doc);
        inline(getCell(r.get(1),1,"A"),"逐日学习 · App归档记录 v1");
        for(int j=0;j<ARCHIVE_HEADER.length;j++)inline(getCell(r.get(2),2,String.valueOf((char)('A'+j))),ARCHIVE_HEADER[j]);
        if(!p.sheets.containsKey(ARCHIVE_SHEET))for(int k=1;k<=2;k++){Element e=r.get(k);for(Element c:children(e,"c"))if(col(c.getAttribute("r")).compareTo("C")>0)e.removeChild(c);}
        int rn=3;
        for(Map.Entry<String,Record> pair:rows.entrySet()){
            Element e=view.newRow(rn);
            inline(getCell(e,rn,"A"),pair.getKey());inline(getCell(e,rn,"B"),pair.getValue().status);inline(getCell(e,rn,"C"),pair.getValue().note);
            for(Element c:children(e,"c"))if(col(c.getAttribute("r")).compareTo("C")>0)e.removeChild(c);
            rn++;
        }
        bounds(doc,"C",rn-1);p.parts.put(path,bytes(doc));
    }

}
