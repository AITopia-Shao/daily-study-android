package cn.study.offline;

import java.nio.file.*;
import java.util.*;
public final class TemplateSmoke {
    private static void require(boolean b, String msg) { if (!b) throw new AssertionError(msg); }

    public static void main(String[] args) throws Exception {
        var raw = WorkbookCodec.read(Files.readAllBytes(Path.of(args[0])));
        require(raw.tasks.size() == 5 && raw.nodes.size() == 8 && raw.history.isEmpty(), "demo-only input");
        require(raw.records.values().stream().allMatch(r -> r.note.isEmpty() && r.status.equals("未开始")), "no check-ins");
        byte[] bytes = WorkbookCodec.export(raw, null, null, null);
        Files.write(Path.of(args[1]), bytes);
        var starter = WorkbookCodec.read(bytes);
        require(starter.tasks.size() == 5 && starter.archivedRecords.isEmpty(), "clean starter");
        var rec = Map.of("demo-1", new WorkbookCodec.Record("已完成", "一行\n二行"));
        byte[] backup = WorkbookCodec.export(starter, rec, Map.of("蓝桥", "晋级"), Map.of("demo-sitting-3-1", "通过"));
        var check = WorkbookCodec.read(backup);
        require(check.records.get("demo-1").note.equals("一行\n二行"), "note round-trip");
        require(check.records.get("demo-1").status.equals("已完成"), "status round-trip");
        require(check.datedResults.get("demo-sitting-3-1").equals("通过"), "separate sitting");
        require(check.legacyResults.get("六级").equals("待定"), "independent first sitting");
        require(check.tasks.stream().filter(t -> t.active(check.legacyResults)).count() == 3, "mutually exclusive branch");
        System.out.println("Template and XLSX round-trip OK");
    }
}
