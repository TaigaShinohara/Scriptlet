// プリセット: 次の給料日（ネット不要）
// 給料日は毎月25日想定。違う人は下の PAYDAY を書き換えて
const PAYDAY = 25;
const now = new Date();
const y = now.getFullYear(), m = now.getMonth(), d = now.getDate();
let next = new Date(y, m, PAYDAY);
if (d > PAYDAY) next = new Date(y, m + 1, PAYDAY);
const days = Math.round((new Date(next.getFullYear(), next.getMonth(), next.getDate()) - new Date(y, m, d)) / 86400000);
const widget = new ListWidget();
widget.backgroundColor = new Color("#132117");
widget.setPadding(14, 14, 14, 14);
const title = widget.addText("💴 次の給料日");
title.font = Font.boldSystemFont(14);
title.textColor = new Color("#86efac");
widget.addSpacer(10);
if (days === 0) {
  const big = widget.addText("今日です！");
  big.font = Font.boldSystemFont(30);
  big.textColor = new Color("#ffffff");
} else {
  const big = widget.addText("あと " + days + " 日");
  big.font = Font.boldSystemFont(30);
  big.textColor = new Color("#ffffff");
  const sub = widget.addText((next.getMonth() + 1) + "月" + next.getDate() + "日（毎月" + PAYDAY + "日想定）");
  sub.font = Font.systemFont(12);
  sub.textColor = new Color("#7fae8f");
}
widget.addSpacer(4);
const passed = Math.min(d, PAYDAY);
const row = widget.addStack();
row.layoutHorizontally();
row.addProgress(passed / PAYDAY, "#4ade80", "#1d2b22");
Script.setWidget(widget);