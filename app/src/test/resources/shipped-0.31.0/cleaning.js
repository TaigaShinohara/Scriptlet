// プリセット: 今日の掃除スポット（ネット不要）
// 1日1か所だけ。全部やらない、今日の分だけ
const SPOTS = [
  { name: "玄関", tip: "靴を全部出して、たたきを拭く" },
  { name: "キッチンのシンク", tip: "スポンジで磨いて水気を拭き取る" },
  { name: "洗面台", tip: "鏡と蛇口を拭くだけで印象が変わる" },
  { name: "トイレ", tip: "便座の裏と床をさっと拭く" },
  { name: "お風呂の排水口", tip: "髪を取り、ぬめりを落とす" },
  { name: "冷蔵庫の野菜室", tip: "古いものを出して拭き掃除" },
  { name: "デスク周り", tip: "ケーブルとモニタ裏のほこり" },
  { name: "窓ガラス1枚", tip: "今日は1枚だけ、濡れ拭き→乾拭き" },
  { name: "クローゼットの床", tip: "掃除機をかけて風を通す" },
  { name: "ゴミ箱", tip: "中を洗って日光に当てる" },
  { name: "エアコンのフィルター", tip: "外して水洗い（よく乾かす）" },
  { name: "靴箱", tip: "履かない靴を1足手放す" },
  { name: "ベランダ", tip: "排水口の落ち葉を取る" },
  { name: "カーテン", tip: "洗濯機で洗う（ネット使用）" },
];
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
const item = SPOTS[Math.floor(mulberry32(seedNum * 5)() * SPOTS.length)];
const widget = new ListWidget();
widget.backgroundColor = new Color("#0f2027");
widget.setPadding(14, 14, 14, 14);
const title = widget.addText("🧹 今日の掃除スポット");
title.font = Font.boldSystemFont(14);
title.textColor = new Color("#7dd3fc");
widget.addSpacer(8);
const big = widget.addText(item.name);
big.font = Font.boldSystemFont(22);
big.textColor = new Color("#ffffff");
widget.addSpacer(4);
const tip = widget.addText(item.tip);
tip.font = Font.systemFont(13);
tip.textColor = new Color("#c3dbe8");
widget.addSpacer(4);
const foot = widget.addText("今日はここだけ。5分で十分です");
foot.font = Font.systemFont(11);
foot.textColor = new Color("#7fa3b5");
Script.setWidget(widget);