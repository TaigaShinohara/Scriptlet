// プリセット: ゴミの日（曜日で判定、ネット不要）
// ↓のルールを自分の地域に書き換えて使う想定のテンプレ。
// 0=日 1=月 2=火 3=水 4=木 5=金 6=土 ／「」内は表示名
const RULES = {
  1: "燃えるゴミ", 4: "燃えるゴミ",
  2: "資源ゴミ（缶・びん・ペット）",
  3: "燃えないゴミ",
  5: "プラスチック",
  6: "古紙・ダンボール",
  0: "収集なし"
};
const WD = ["日", "月", "火", "水", "木", "金", "土"];
const now = new Date();
const widget = new ListWidget();
widget.backgroundColor = new Color("#14231d");
widget.setPadding(14, 14, 14, 14);
const title = widget.addText("🗑 今日のゴミ");
title.font = Font.boldSystemFont(14);
title.textColor = new Color("#86efac");
widget.addSpacer(10);
const today = RULES[now.getDay()];
const big = widget.addText(today);
big.font = Font.boldSystemFont(today.length > 8 ? 20 : 26);
big.textColor = new Color("#ffffff");
widget.addSpacer(6);
const tmr = new Date(now.getTime() + 86400000);
const sub = widget.addText("明日（" + WD[tmr.getDay()] + "）は " + RULES[tmr.getDay()]);
sub.font = Font.systemFont(13);
sub.textColor = new Color("#a7c4b5");
widget.addSpacer(4);
const note = widget.addText("※ ルールはコード内の RULES を書き換えてください");
note.font = Font.systemFont(11);
note.textColor = new Color("#5f7a6a");
Script.setWidget(widget);