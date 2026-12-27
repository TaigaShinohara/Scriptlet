// プリセット: 今日の献立（ネット不要）
// 主菜＋副菜＋汁物を日替わりで組み合わせる、夕食の迷い解消
const MAINS = ["鶏の照り焼き", "鮭の塩焼き", "豚の生姜焼き", "麻婆豆腐", "鶏の唐揚げ", "サバの味噌煮", "ハンバーグ", "肉じゃが", "エビチリ", "親子丼", "豚キムチ炒め", "ブリの照り焼き", "カレイの煮付け", "鶏の南蛮漬け", "回鍋肉"];
const SIDES = ["ほうれん草のおひたし", "きんぴらごぼう", "ポテトサラダ", "冷奴", "もやしナムル", "ひじきの煮物", "トマトのマリネ", "ブロッコリーの胡麻和え", "切り干し大根", "ピーマンの塩昆布和え", "なすの揚げ浸し", "かぼちゃの煮物"];
const SOUPS = ["わかめと豆腐の味噌汁", "大根と油揚げの味噌汁", "玉ねぎのコンソメスープ", "豚汁", "けんちん汁", "卵スープ", "あさりの味噌汁", "野菜たっぷりミネストローネ", "もずくスープ", "なめこの味噌汁"];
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
const rnd = mulberry32(seedNum * 79 + 19);
function pick(arr) { return arr[Math.floor(rnd() * arr.length)]; }
const widget = new ListWidget();
widget.backgroundColor = new Color("#20130d");
widget.setPadding(14, 14, 14, 14);
const title = widget.addText("🍳 今日の献立");
title.font = Font.boldSystemFont(14);
title.textColor = new Color("#ffcf9e");
widget.addSpacer(8);
[["主菜", pick(MAINS)], ["副菜", pick(SIDES)], ["汁物", pick(SOUPS)]].forEach(function (pair, i) {
  if (i > 0) widget.addSpacer(4);
  const t = widget.addText(pair[0] + "　" + pair[1]);
  t.font = i === 0 ? Font.boldSystemFont(17) : Font.systemFont(14);
  t.textColor = new Color(i === 0 ? "#ffffff" : "#e8d9c6");
});
widget.addSpacer(6);
const foot = widget.addText("迷ったらこれ。毎日組み合わせが変わります");
foot.font = Font.systemFont(11);
foot.textColor = new Color("#a08b6d");
Script.setWidget(widget);