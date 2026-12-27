// プリセット: 誕生日カウント（大切な日まであと何日、ネット不要）
// ↓の名前と月日を書き換えて使う想定のテンプレ
const WHO = "大切な人";
const MONTH = 4, DAY = 29; // 例: 4月29日
function dayDiff(a, b) {
  const da = new Date(a.getFullYear(), a.getMonth(), a.getDate());
  const db = new Date(b.getFullYear(), b.getMonth(), b.getDate());
  return Math.round((db - da) / 86400000);
}
const now = new Date();
let target = new Date(now.getFullYear(), MONTH - 1, DAY);
if (dayDiff(now, target) < 0) target = new Date(now.getFullYear() + 1, MONTH - 1, DAY);
const left = dayDiff(now, target);
const widget = new ListWidget();
widget.backgroundColor = new Color("#2b1428");
widget.setPadding(14, 14, 14, 14);
const title = widget.addText("🎂 " + WHO + "の誕生日");
title.font = Font.boldSystemFont(14);
title.textColor = new Color("#f78fb8");
widget.addSpacer(10);
if (left === 0) {
  const big = widget.addText("今日です！🎉");
  big.font = Font.boldSystemFont(30);
  big.textColor = new Color("#facc15");
} else {
  const row = widget.addStack();
  row.layoutHorizontally();
  row.alignItems = "center";
  const a = row.addText("あと ");
  a.font = Font.systemFont(16);
  a.textColor = new Color("#d8cfc2");
  const n = row.addText("" + left);
  n.font = Font.boldSystemFont(40);
  n.textColor = new Color("#ffffff");
  const b = row.addText(" 日");
  b.font = Font.systemFont(16);
  b.textColor = new Color("#d8cfc2");
}
widget.addSpacer(4);
const sub = widget.addText((target.getMonth() + 1) + "月" + target.getDate() + "日");
sub.font = Font.systemFont(12);
sub.textColor = new Color("#9d8fc7");
Script.setWidget(widget);