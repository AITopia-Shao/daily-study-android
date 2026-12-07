"""Generate a starter XLSX from scratch. No existing workbook is read."""
import sys
from datetime import date, timedelta
from pathlib import Path
from openpyxl import Workbook
from openpyxl.styles import Font, PatternFill
from openpyxl.utils import get_column_letter

out = Path(sys.argv[1])
demo = date(2030, 1, 7)
subjects = ["数学", "算法", "408", "英语", "AI科研", "Anki", "周复盘"]
gates = ["蓝桥", "CMC", "六级", "雅思"]
view = ["日期", "阶段", "教材与题号", "训练内容", "分钟", "状态", "登记／笔记", "选中行"]
w = Workbook()
w.remove(w.active)
w.properties.creator = "逐日学习"
w.properties.title = "Excel 格式示例（全部为虚构数据）"

def sheet(name, columns):
    s = w.create_sheet(name)
    s.append([name + " · 示例模板"])
    s.append(columns)
    s.freeze_panes = "A3"
    s["A1"].font = Font(bold=True, size=14)
    for i, c in enumerate(s[2], 1):
        c.fill = PatternFill("solid", fgColor="154E50")
        c.font = Font(bold=True, color="FFFFFF")
        s.column_dimensions[get_column_letter(i)].width = 18
    return s

help_ = sheet("使用说明", ["入口", "使用方法"])
help_.append(["示例工作簿", "所有任务、场次、日期均为虚构示例；导入你的副本前请替换。"])
help_.append(["任务登记", "改计划请编辑任务登记；自动列在 App 导出时重算。"])
dash = sheet("进度矩阵", ["学科", "计划学时", "已完成学时", "完成率"])
for name in subjects + ["合计"]:
    dash.append([name])
toggle = sheet("结果开关", ["项目", "当前结果", "触发依据", "影响范围"])
for name in gates:
    toggle.append([name, "待定"])
sheet("每日索引", ["日期", "计划分钟", "完成分钟", "完成率", "当天任务", "日程节点"])
task = sheet("任务登记", ["日期", "学科", "阶段", "教材与题号", "训练内容", "分钟", "任务 ID", "时位 ID", "分支", "条件", "当前有效", "状态", "笔记", "完成分钟", "资料链接"])
task.column_dimensions["E"].width = 30
task.append([demo, "数学", "示例阶段", "", "示例：整理一个概念", 25, "demo-1", "demo-1"])
task.append([demo + timedelta(days=1), "英语", "示例阶段", "", "示例：复述一段短文", 20, "demo-2", "demo-2"])
for i, condition in enumerate(["待定", "晋级", "未晋级"], 1):
    task.append([demo + timedelta(days=2), "算法", "示例分支", "", "示例：" + condition, 20, f"demo-branch-{i}", "demo-branch", "蓝桥", condition])
for name in subjects:
    sheet(name, view).column_dimensions["H"].hidden = True
sheet("周预算", ["周一", "计划学时", "保留列", "保留列", "周备注"])
node = sheet("节点", ["日期", "节点", "安排", "日期属性", "场次 ID", "项目", "场次类型"])
for i, name in enumerate(gates, 1):
    for offset, role in enumerate(["首场", "后续"]):
        node.append([demo + timedelta(days=(i + offset * 5) * 7), "示例·" + name + role, "", "示例日期", f"demo-sitting-{i}-{offset}", name, role])
sheet("算法原题记录", ["原序号", "平台", "题号", "原题名", "原练习点", "原状态快照", "首次独立AC", "题目链接", "原笔记", "旧版任务日期", "旧版任务编号", "关联日期", "前往训练"])
sheet("408教材索引", ["科目", "原书小节", "复习指导", "正文起页（PDF）", "习题定位（PDF）", "答案起页", "原书题号／范围", "同科讲义对应书签"])
for s in [task, node, w["每日索引"]] + [w[n] for n in subjects] + [w["周预算"]]:
    s.cell(3, 1).number_format = "yyyy-mm-dd"
    if s in [task, node]:
        for row in range(3, s.max_row + 1):
            s.cell(row, 1).number_format = "yyyy-mm-dd"
out.parent.mkdir(parents=True, exist_ok=True)
w.save(out)
