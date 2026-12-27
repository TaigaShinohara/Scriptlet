// プリセット: 東京の天気 3.2（Open-Meteo、APIキー不要の実データ）
// 3.1の全機能（気温曲線・降水確率・太陽の弧・7日間予報・時間帯パレット）に
// 「キャッシュ優先」を追加：30分以内のデータが端末内にあれば通信せず即表示し、
// 時間切れそのものを起きにくくした。古い時だけ取りに行き、失敗したら前回分を出す。
function codeInfo(c) {
  if (c === 0) return ["☀️", "快晴"];
  if (c <= 2) return ["🌤️", "晴れ"];
  if (c === 3) return ["☁️", "曇り"];
  if (c === 45 || c === 48) return ["🌫️", "霧"];
  if (c >= 51 && c <= 57) return ["🌦️", "霧雨"];
  if (c >= 61 && c <= 67) return ["🌧️", "雨"];
  if (c >= 71 && c <= 77) return ["🌨️", "雪"];
  if (c >= 80 && c <= 82) return ["🌦️", "にわか雨"];
  if (c >= 85 && c <= 86) return ["🌨️", "雪"];
  if (c >= 95) return ["⛈️", "雷雨"];
  return ["🌡️", "—"];
}
function codeKanji(c) {
  if (c === 0) return "快晴";
  if (c <= 2) return "晴れ";
  if (c === 3) return "曇り";
  if (c === 45 || c === 48) return "霧";
  if (c >= 51 && c <= 57) return "霧雨";
  if (c >= 61 && c <= 67) return "雨";
  if (c >= 71 && c <= 77) return "雪";
  if (c >= 80 && c <= 82) return "にわか雨";
  if (c >= 95) return "雷雨";
  return "—";
}
const pad2 = function (n) { return String(n).padStart(2, "0"); };
const DIRS = ["北", "北北東", "北東", "東北東", "東", "東南東", "南東", "南南東", "南", "南南西", "南西", "西南西", "西", "西北西", "北西", "北北西"];
function uvLabel(uv) {
  if (uv == null) return "—";
  if (uv < 3) return "弱い";
  if (uv < 6) return "中程度";
  if (uv < 8) return "強い";
  if (uv < 11) return "非常に強い";
  return "極端に強い";
}
function tempColor(t) {
  if (t < 5) return "#7cc7f0";
  if (t < 13) return "#4dd0e1";
  if (t < 20) return "#aed581";
  if (t < 27) return "#ffb74d";
  return "#ff8a65";
}

async function loadWeather() {
  const url = "https://api.open-meteo.com/v1/forecast?latitude=35.6762&longitude=139.6503" +
    "&current=temperature_2m,apparent_temperature,weather_code,relative_humidity_2m,wind_speed_10m,wind_direction_10m,pressure_msl" +
    "&hourly=temperature_2m,precipitation_probability" +
    "&daily=weather_code,temperature_2m_max,temperature_2m_min,sunrise,sunset,precipitation_probability_max,uv_index_max" +
    "&forecast_days=7&timezone=Asia%2FTokyo";
  // Cache-first: data younger than 30 minutes renders instantly with NO
  // network at all, so a slow connection cannot time the widget out.
  let cached = null;
  const raw = Storage.get("wx_cache");
  if (raw) {
    try {
      const d = JSON.parse(raw);
      // Caches written by older versions lack the new fields; treat as a miss.
      if (d.hourly && d.hourly.precipitation_probability && d.daily && d.daily.time && d.daily.uv_index_max) {
        cached = { d: d, cachedAt: Number(Storage.get("wx_cache_at") || 0), stale: false };
      }
    } catch (e) { /* broken cache: ignore and fetch */ }
  }
  if (cached && Date.now() - cached.cachedAt < 30 * 60 * 1000) return cached;
  try {
    const res = await fetch(url);
    const d = await res.json();
    Storage.set("wx_cache", JSON.stringify(d));
    Storage.set("wx_cache_at", String(Date.now()));
    return { d: d, cachedAt: 0, stale: false };
  } catch (e) {
    if (cached) { cached.stale = true; return cached; }
    throw e;
  }
}

// A cache from an earlier day starts at that day. Drop the past days so that
// index 0 is today again; the old "current" reading is replaced by today's
// hourly forecast, and readings that have no forecast are left out.
function alignToToday(d, nowMs) {
  const jst = new Date(nowMs + 9 * 3600000);
  const today = jst.toISOString().slice(0, 10);
  const from = d.daily.time.indexOf(today);
  if (from === 0) return false;
  if (from < 0) throw new Error("保存済みの予報が古いため表示できません");
  Object.keys(d.daily).forEach(function (k) { d.daily[k] = d.daily[k].slice(from); });
  Object.keys(d.hourly).forEach(function (k) { d.hourly[k] = d.hourly[k].slice(from * 24); });
  d.current = {
    temperature_2m: d.hourly.temperature_2m[jst.getUTCHours()],
    weather_code: d.daily.weather_code[0]
  };
  return true;
}

const now = new Date();
const hour = now.getHours();
// Soft palettes by time of day: night is a gentle indigo (a beautiful sky,
// not a rugged navy); morning/day/dusk are light pastels with warm ink.
const PALETTES = [
  { bg: "#34365E", ink: "#FFFFFF", sub: "#C9CDF2", accent: "#FFC7DD", curve: "#AEE7FF", precip: "#8FD0F5", track: "#ffffff2e", todayHi: "#ffffff22", warn: "#FFAB7A" },
  { bg: "#FFE9D2", ink: "#5B4232", sub: "#9A7B5F", accent: "#E65100", curve: "#E8873A", precip: "#3FA9D9", track: "#5b42331f", todayHi: "#ffffff80", warn: "#E65100" },
  { bg: "#DFF4FC", ink: "#23485C", sub: "#5E8296", accent: "#0277BD", curve: "#2E97C9", precip: "#3FA9D9", track: "#23485c1f", todayHi: "#ffffff80", warn: "#E65100" },
  { bg: "#F9DCE9", ink: "#55263F", sub: "#96617C", accent: "#C2185B", curve: "#D6337C", precip: "#7A6FD0", track: "#55263f1f", todayHi: "#ffffff80", warn: "#C2185B" },
];
const pal = PALETTES[hour < 5 || hour >= 19 ? 0 : hour < 10 ? 1 : hour < 16 ? 2 : 3];
const NOW_LINE = "#F08A3C";

const widget = new ListWidget();
widget.backgroundColor = new Color(pal.bg);
widget.setPadding(14, 14, 14, 14);

const head = widget.addStack();
head.layoutHorizontally();
head.alignItems = "center";
const title = head.addText("🌤 東京の天気");
title.font = Font.boldSystemFont(14);
title.textColor = new Color(pal.accent);
head.addSpacer();

try {
  const loaded = await loadWeather();
  const d = loaded.d;
  const forecastOnly = alignToToday(d, Date.now());
  const savedAt = new Date(loaded.cachedAt);
  const savedDay = savedAt.toDateString() === now.toDateString() ? "" : (savedAt.getMonth() + 1) + "/" + savedAt.getDate() + " ";
  const upd = head.addText(
    loaded.cachedAt > 0
      ? "前回 " + savedDay + pad2(savedAt.getHours()) + ":" + pad2(savedAt.getMinutes())
      : "更新 " + pad2(now.getHours()) + ":" + pad2(now.getMinutes())
  );
  upd.font = Font.systemFont(10);
  upd.textColor = new Color(loaded.cachedAt > 0 ? pal.warn : pal.sub);
  const credit = widget.addLink("Weather data by Open-Meteo.com", "https://open-meteo.com/");
  credit.font = Font.systemFont(9);
  credit.textColor = new Color(pal.sub);

  // ---- Hero: condition + big temperature ----
  widget.addSpacer(6);
  const info = codeInfo(d.current.weather_code);
  const big = widget.addStack();
  big.layoutHorizontally();
  big.alignItems = "center";
  const em = big.addText(info[0]);
  em.font = Font.systemFont(30);
  const temp = big.addText(" " + Math.round(d.current.temperature_2m) + "°");
  temp.font = Font.boldSystemFont(34);
  temp.textColor = new Color(pal.ink);
  const lab = big.addText(" " + info[1]);
  lab.font = Font.systemFont(14);
  lab.textColor = new Color(pal.sub);
  const feel = big.addText(
    (forecastOnly ? "  予報 " : "  体感 " + Math.round(d.current.apparent_temperature) + "° ／ ") +
    Math.round(d.daily.temperature_2m_max[0]) + "°-" + Math.round(d.daily.temperature_2m_min[0]) + "°"
  );
  feel.font = Font.systemFont(11);
  feel.textColor = new Color(pal.sub);

  // ---- Canvas 1: 24h temperature curve + precipitation probability ----
  widget.addSpacer(8);
  const temps = d.hourly.temperature_2m.slice(0, 24);
  const probs = (d.hourly.precipitation_probability || []).slice(0, 24);
  let tMin = Math.min.apply(null, temps);
  let tMax = Math.max.apply(null, temps);
  if (tMax - tMin < 4) { tMax += 2; tMin -= 2; }
  const W = 304, plotL = 26, plotR = 282, plotT = 12, plotB = 46, barBase = 62;
  const cv = widget.addCanvas(W, 76);
  const xFor = function (h) { return plotL + (plotR - plotL) * (h / 23); };
  const yFor = function (t) { return plotB - (plotB - plotT) * ((t - tMin) / (tMax - tMin)); };
  for (let h = 0; h < 24; h++) {
    const p = probs[h] || 0;
    if (p > 0) cv.rect(xFor(h) - 3, barBase - Math.round(p * 0.14), 6, Math.round(p * 0.14), pal.precip);
    if (h > 0) cv.line(xFor(h - 1), yFor(temps[h - 1]), xFor(h), yFor(temps[h]), pal.curve, 2);
  }
  for (let h = 0; h < 24; h += 3) cv.circle(xFor(h), yFor(temps[h]), 2, pal.ink);
  const nowX = xFor(hour + now.getMinutes() / 60);
  cv.line(nowX, 8, nowX, barBase, NOW_LINE, 2);
  cv.circle(nowX, yFor(d.current.temperature_2m), 3, NOW_LINE);
  cv.text(2, 0, Math.round(tMax) + "°", 9, pal.ink, false);
  cv.text(2, plotB - 2, Math.round(tMin) + "°", 9, pal.sub, false);
  const pMax = Math.max.apply(null, probs.concat([0]));
  if (pMax > 0) cv.text(plotR - 52, barBase - 16, "降水 " + pMax + "%", 9, pal.precip, false);
  const hourMarks = [0, 6, 12, 18, 23];
  for (const hm of hourMarks) cv.text(xFor(hm) - 8, 66, hm + "時", 8, pal.sub, false);

  // ---- Canvas 2: the sun's arc ----
  const riseMin = Number(String(d.daily.sunrise[0]).slice(11, 13)) * 60 + Number(String(d.daily.sunrise[0]).slice(14, 16));
  const setMin = Number(String(d.daily.sunset[0]).slice(11, 13)) * 60 + Number(String(d.daily.sunset[0]).slice(14, 16));
  const nowMin = hour * 60 + now.getMinutes();
  const sunT = Math.max(0, Math.min(1, (nowMin - riseMin) / Math.max(1, setMin - riseMin)));
  const sc = widget.addCanvas(W, 40);
  const cx = 152, horizon = 32, rx = 128, ry = 24;
  sc.line(8, horizon, 296, horizon, pal.sub, 1);
  let px = cx - rx, py = horizon;
  for (let i = 1; i <= 24; i++) {
    const a = Math.PI * (i / 24);
    const x = cx - rx * Math.cos(a);
    const y = horizon - ry * Math.sin(a);
    sc.line(px, py, x, y, "#F5A623", 2);
    px = x; py = y;
  }
  const sunA = Math.PI * sunT;
  const sunX = cx - rx * Math.cos(sunA);
  const sunY = horizon - ry * Math.sin(sunA);
  sc.circle(sunX, sunY, nowMin >= riseMin && nowMin <= setMin ? 5 : 3, "#FFB300");
  const dayLen = setMin - riseMin;
  const sunLine = widget.addText(
    "🌅 " + String(d.daily.sunrise[0]).slice(11, 16) + "　🌇 " + String(d.daily.sunset[0]).slice(11, 16) +
    "　☀️ 日照 " + Math.floor(dayLen / 60) + "時間" + pad2(dayLen % 60) + "分"
  );
  sunLine.font = Font.systemFont(11);
  sunLine.textColor = new Color(pal.sub);

  // ---- Detail line: humidity / wind / pressure / UV ----
  const dir = DIRS[Math.round((d.current.wind_direction_10m || 0) / 22.5) % 16];
  const det = widget.addText(
    (forecastOnly ? "" :
      "💧湿度 " + d.current.relative_humidity_2m + "%　🌬️風 " + dir + " " + Math.round(d.current.wind_speed_10m) + "km/h" +
      "　🧭気圧 " + Math.round(d.current.pressure_msl) + "hPa　") +
    "☀️UV " + uvLabel(d.daily.uv_index_max[0])
  );
  det.font = Font.systemFont(11);
  det.textColor = new Color(pal.sub);

  // ---- Canvas 3: 7-day forecast with temperature range bars ----
  widget.addSpacer(8);
  const dayCount = Math.min(7, d.daily.time.length);
  let wMin = Infinity, wMax = -Infinity;
  for (let i = 0; i < dayCount; i++) {
    wMin = Math.min(wMin, d.daily.temperature_2m_min[i]);
    wMax = Math.max(wMax, d.daily.temperature_2m_max[i]);
  }
  if (wMax - wMin < 6) { wMax += 3; wMin -= 3; }
  const fc = widget.addCanvas(W, 130);
  const WD = ["日", "月", "火", "水", "木", "金", "土"];
  const barL = 128, barR = 262;
  const bx = function (t) { return barL + (barR - barL) * ((t - wMin) / (wMax - wMin)); };
  for (let i = 0; i < dayCount; i++) {
    const date = new Date(now.getFullYear(), now.getMonth(), now.getDate() + i);
    const y = 4 + i * 18;
    if (i === 0) {
      fc.roundRect(0, y - 2, W, 17, 6, pal.todayHi);
      fc.text(4, y + 1, "今日", 10, pal.warn, true);
    } else {
      fc.text(4, y + 1, WD[date.getDay()] + "曜", 10, pal.ink, false);
    }
    fc.text(36, y + 1, codeKanji(d.daily.weather_code[i]), 10, pal.ink, false);
    const rain = d.daily.precipitation_probability_max[i] || 0;
    if (rain >= 30) fc.text(74, y + 1, rain + "%", 9, pal.precip, false);
    fc.text(100, y + 1, Math.round(d.daily.temperature_2m_min[i]) + "°", 10, pal.sub, false);
    fc.roundRect(barL, y + 3, barR - barL, 7, 3, pal.track);
    const x1 = bx(d.daily.temperature_2m_min[i]);
    const x2 = bx(d.daily.temperature_2m_max[i]);
    const mid = (x1 + x2) / 2;
    fc.roundRect(x1, y + 3, Math.max(3, mid - x1), 7, 3, tempColor(d.daily.temperature_2m_min[i]));
    fc.roundRect(mid, y + 3, Math.max(3, x2 - mid), 7, 3, tempColor(d.daily.temperature_2m_max[i]));
    if (i === 0) {
      const cxNow = bx(d.current.temperature_2m);
      fc.circle(cxNow, y + 6, 3, pal.ink);
    }
    fc.text(270, y + 1, Math.round(d.daily.temperature_2m_max[i]) + "°", 10, pal.ink, true);
  }

  if (loaded.stale) {
    const note = widget.addText("※ 通信できないため、前回取得したデータを表示しています");
    note.font = Font.systemFont(10);
    note.textColor = new Color(pal.warn);
  }
} catch (e) {
  const err = widget.addText("取得に失敗: " + e.message);
  err.font = Font.systemFont(13);
  err.textColor = new Color(pal.warn);
  const hint = widget.addText("通信できる場所で、ウィジェットをタップすると再取得します。");
  hint.font = Font.systemFont(11);
  hint.textColor = new Color(pal.sub);
}

Script.setWidget(widget);