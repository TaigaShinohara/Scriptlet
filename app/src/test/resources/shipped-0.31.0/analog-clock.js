// プリセット: アナログ時計（Canvasで文字盤・目盛り・針まで全部描く）
// ウィジェットは更新時点の時刻を表示します（タップで再描画）
const widget = new ListWidget();
widget.backgroundColor = new Color("#111827");
widget.setPadding(12, 12, 12, 12);

const now = new Date();
const dow = "日月火水木金土"[now.getDay()];
const dateText = widget.addText((now.getMonth() + 1) + "月" + now.getDate() + "日（" + dow + "）");
dateText.font = Font.boldSystemFont(13);
dateText.textColor = new Color("#f78fb8");
dateText.align = "center";

const row = widget.addStack();
row.layoutHorizontally();
row.addSpacer();
const S = 148, C = S / 2, R = 70;
const cv = row.addCanvas(S, S);
cv.circle(C, C, R + 4, "#1f2937");

function hand(angleDeg, len) {
  const rad = angleDeg * Math.PI / 180;
  return [C + len * Math.sin(rad), C - len * Math.cos(rad)];
}
// 目盛り（60本、5分刻みは太く）
for (let m = 0; m < 60; m++) {
  const big = m % 5 === 0;
  const a = m * 6;
  const p1 = hand(a, big ? 56 : 61);
  const p2 = hand(a, 66);
  cv.line(p1[0], p1[1], p2[0], p2[1], big ? "#e5e7eb" : "#4b5563", big ? 2 : 1);
}
// 数字（12・3・6・9）
cv.text(C - 6, 10, "12", 12, "#9ca3af", true);
cv.text(S - 18, C - 6, "3", 12, "#9ca3af", true);
cv.text(C - 3, S - 22, "6", 12, "#9ca3af", true);
cv.text(10, C - 6, "9", 12, "#9ca3af", true);

const h = now.getHours(), mi = now.getMinutes(), se = now.getSeconds();
const hp = hand((h % 12) * 30 + mi * 0.5, 38);
cv.line(C, C, hp[0], hp[1], "#ffffff", 6);
const mp = hand(mi * 6 + se * 0.1, 54);
cv.line(C, C, mp[0], mp[1], "#ffffff", 4);
const sp = hand(se * 6, 60);
cv.line(C, C, sp[0], sp[1], "#f78fb8", 2);
cv.circle(C, C, 4, "#f78fb8");
row.addSpacer();

const cap = widget.addText("タップで更新");
cap.font = Font.systemFont(10);
cap.textColor = new Color("#6b7280");
cap.align = "center";

Script.setWidget(widget);