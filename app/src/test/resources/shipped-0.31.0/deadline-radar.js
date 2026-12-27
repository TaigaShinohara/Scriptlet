// 📅 期限レーダー（下の ITEMS を書き換えて使う）
const ITEMS=[
 {title:"ポイント失効", date:"2026-12-05", kind:"ポイント", repeat:"yearly"},
 {title:"サブスク更新", date:"2026-12-25", kind:"サブスク", repeat:"monthly", amount:1743},
 {title:"年会費の確認", date:"2027-03-15", kind:"支払い", repeat:"yearly"},
 {title:"保険の更新", date:"2027-06-10", kind:"手続き", repeat:"yearly"}
];
const DAY = 86400000;
function parseD(s) {
  const parts = /^(\d{4})-(\d{2})-(\d{2})$/.exec(s);
  if (!parts) return null;
  const year = Number(parts[1]), month = Number(parts[2]) - 1, day = Number(parts[3]);
  const d = new Date(Date.UTC(year, month, day));
  return d.getUTCFullYear() === year && d.getUTCMonth() === month && d.getUTCDate() === day ? d : null;
}
function nextDate(anchor, repeat, today) {
  if (anchor >= today || (repeat !== "monthly" && repeat !== "yearly")) return anchor;
  const monthly = repeat === "monthly";
  const year = today.getUTCFullYear();
  const month = monthly ? today.getUTCMonth() : anchor.getUTCMonth();
  function occurrence(y, m) {
    const lastDay = new Date(Date.UTC(y, m + 1, 0)).getUTCDate();
    return new Date(Date.UTC(y, m, Math.min(anchor.getUTCDate(), lastDay)));
  }
  const thisPeriod = occurrence(year, month);
  if (thisPeriod >= today) return thisPeriod;
  return monthly ? occurrence(year, month + 1) : occurrence(year + 1, month);
}
function fmt(n){return (""+n).replace(/\B(?=(\d{3})+(?!\d))/g,",");}
const now = new Date();
const today = new Date(Date.UTC(now.getFullYear(), now.getMonth(), now.getDate()));
const ups = [], past = [];
let invalid = 0;
for (const it of ITEMS) {
  const anchor = parseD(it.date);
  if (!anchor) { invalid++; continue; }
  const next = nextDate(anchor, it.repeat, today);
  if (next >= today) ups.push({ ...it, next });
  else if ((today - next) / DAY <= 30) past.push({ ...it, next });
}
ups.sort((a,b) => a.next - b.next);
past.sort((a,b) => b.next - a.next);
function colorFor(days){ if(days<=7)return "#c2185b"; if(days<=30)return "#e65100"; return "#555555"; }
function md(d){return (d.getUTCMonth()+1)+"/"+d.getUTCDate();}
const widget=new ListWidget();widget.setPadding(12,14,12,14);
const h=widget.addText("📅 ちかい期限");h.font=Font.boldSystemFont(14);h.textColor=new Color("#0277bd");
if(ups.length===0){ const t=widget.addText("今後の期限はありません");t.font=Font.boldSystemFont(16); }
for(const it of ups.slice(0,3)){
 const days=(it.next-today)/DAY;
 const label=days===0?"今日":("あと "+days+" 日");
 const t=widget.addText(label+" ・ "+it.title);t.font=Font.boldSystemFont(16);t.textColor=new Color(colorFor(days));
 let sub=it.kind+" ・ "+md(it.next);
 if(it.amount)sub+=" ・ ¥"+fmt(it.amount);
 const s=widget.addText(sub);s.font=Font.systemFont(10);s.textColor=new Color("#888888");
}
if(past.length>0){ const p0=past[0]; const pt=widget.addText("過ぎたもの："+p0.title+"（"+md(p0.next)+"）");pt.font=Font.systemFont(10);pt.textColor=new Color("#aaaaaa"); }
const f=widget.addText(invalid>0 ? "ITEMS の日付を確認してください（YYYY-MM-DD）" : "期限はスクリプト内の ITEMS で変更できます");f.font=Font.systemFont(10);f.textColor=new Color("#888888");
Script.setWidget(widget);