// プリセット: ランチ占い（今日のランチを日替わりで決定、ネット不要）
// 迷う時間を消す係。決められたら、あとは従うだけ
function mulberry32(a) {
  return function () {
    a |= 0; a = a + 0x6D2B79F5 | 0;
    let x = Math.imul(a ^ a >>> 15, 1 | a);
    x = x + Math.imul(x ^ x >>> 7, 61 | x) ^ x;
    return ((x ^ x >>> 14) >>> 0) / 4294967296;
  };
}
const now = new Date();
const seedNum = now.getFullYear() * 10000 + (now.getMonth() + 1) * 100 + now.getDate();
const rnd = mulberry32(seedNum * 37 + 17);
const MENU = [
  ["🍜", "ラーメン", "今日は麺の日。替え玉は自由"],
  ["🍛", "カレー", "スパイスで午後を乗り切る"],
  ["🍣", "寿司", "ちょっと贅沢にいく日"],
  ["🍔", "ハンバーガー", "がっつりいくなら今日"],
  ["🍝", "パスタ", "迷ったらトマト系"],
  ["🍱", "定食", "バランスよく、が正解の日"],
  ["🥗", "サラダ＋スープ", "軽めにして午後の眠気を回避"],
  ["🍙", "おにぎり", "軽く済ませて時間を買う日"],
  ["🍤", "天ぷら", "揚げたての音を聞きにいく"],
  ["🥪", "サンドイッチ", "片手で食べられる余裕を"],
  ["🍲", "鍋焼きうどん", "温かいもので整える日"],
  ["🌮", "タコス", "いつもと違う味に挑戦"]
];
const pick = MENU[Math.floor(rnd() * MENU.length)];
const widget = new ListWidget();
widget.backgroundColor = new Color("#2b1d10");
widget.setPadding(14, 14, 14, 14);
const title = widget.addText("🍽 ランチ占い");
title.font = Font.boldSystemFont(14);
title.textColor = new Color("#ffab7a");
widget.addSpacer(10);
const big = widget.addText(pick[0] + " " + pick[1]);
big.font = Font.boldSystemFont(28);
big.textColor = new Color("#ffffff");
widget.addSpacer(4);
const sub = widget.addText(pick[2]);
sub.font = Font.systemFont(13);
sub.textColor = new Color("#e8dcc8");
widget.addSpacer(4);
const note = widget.addText("今日の分は決定済みです（占い）");
note.font = Font.systemFont(11);
note.textColor = new Color("#a08b6d");
Script.setWidget(widget);