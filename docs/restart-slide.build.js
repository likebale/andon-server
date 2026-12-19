const pptxgen = require("pptxgenjs");
const { applyTheme } = require("/mnt/skills/public/pptx/scripts/apply_theme.js");

const THEME = {
  name: "Andon",
  headFontFace: "Malgun Gothic",
  bodyFontFace: "Malgun Gothic",
  colors: {
    dk1: "1E242C", lt1: "FFFFFF", dk2: "2B3440", lt2: "F2F4F6",
    accent1: "17A85C", accent2: "E0393F", accent3: "3B9EFF",
    accent4: "F0B429", accent5: "6B7785", accent6: "0F6B3B",
    hlink: "3B9EFF", folHlink: "6B7785",
  },
};

const pres = new pptxgen();
pres.layout = "LAYOUT_WIDE"; // 13.33 x 7.5
pres.title = "WAS 재시작과 TV 재접속";
pres.theme = { headFontFace: THEME.headFontFace, bodyFontFace: THEME.bodyFontFace };
const C = pres.SchemeColor;
const MUTE = "4A5561", GREY = "6B7785", CODE = "0F6B3B";

// ---------- 레이아웃 ----------
pres.defineSlideMaster({
  title: "TITLE_DARK",
  background: { color: C.text1 },
  objects: [
    { placeholder: { options: { name: "title", type: "title", x: 0.8, y: 2.3, w: 11.7, h: 1.4, fontSize: 44, bold: true, color: C.background1, valign: "bottom", align: "left", margin: 0 }, text: "" } },
    { placeholder: { options: { name: "body", type: "body", x: 0.8, y: 3.9, w: 11.7, h: 1.2, fontSize: 20, color: C.background2, valign: "top", align: "left", margin: 0 }, text: "" } },
  ],
});
pres.defineSlideMaster({
  title: "CONTENT",
  background: { color: C.background1 },
  objects: [
    { placeholder: { options: { name: "title", type: "title", x: 0.6, y: 0.35, w: 12.1, h: 0.85, fontSize: 32, bold: true, color: C.text1, valign: "middle", align: "left", margin: 0 }, text: "" } },
    { text: { text: "안돈TV 서버 · WAS 재시작과 TV 재접속 (Java · Tomcat 10.1.63)", options: { x: 0.6, y: 7.0, w: 6, h: 0.3, fontSize: 10, color: C.accent5, margin: 0 } } },
  ],
  slideNumber: { x: 12.2, y: 7.0, w: 0.5, h: 0.3, fontSize: 10, color: C.accent5, align: "right" },
});

let n = 0;
const oname = (s) => `${s}-${++n}`;
const sh = () => ({ type: "outer", color: "000000", opacity: 0.12, blur: 6, offset: 2, angle: 90 });

function card(slide, x, y, w, h, fill = C.background2) {
  slide.addShape(pres.shapes.ROUNDED_RECTANGLE, { x, y, w, h, rectRadius: 0.12, fill: { color: fill }, line: { type: "none" }, objectName: oname("card") });
}
function dot(slide, x, y, d, color, label) {
  slide.addShape(pres.shapes.OVAL, { x, y, w: d, h: d, fill: { color }, line: { type: "none" }, objectName: oname("dot") });
  if (label) slide.addText(label, { x, y, w: d, h: d, fontSize: d >= 0.5 ? 18 : 13, bold: true, color: C.background1, align: "center", valign: "middle", margin: 0, isTextBox: true, objectName: oname("dotlabel") });
}
function text(slide, t, o) {
  slide.addText(t, Object.assign({ margin: 0, isTextBox: true, color: C.text1, fontSize: 14, valign: "top", objectName: oname("txt") }, o));
}
function box(slide, x, y, w, h, title, sub, fill) {
  slide.addShape(pres.shapes.ROUNDED_RECTANGLE, { x, y, w, h, rectRadius: 0.1, fill: { color: fill }, line: { type: "none" }, shadow: sh(), objectName: oname("box") });
  slide.addText([
    { text: title, options: { bold: true, fontSize: 15, color: C.background1, breakLine: !!sub } },
    ...(sub ? [{ text: sub, options: { fontSize: 11, color: C.background1 } }] : []),
  ], { x: x + 0.1, y, w: w - 0.2, h, align: "center", valign: "middle", margin: 0, isTextBox: true, objectName: oname("boxtxt") });
}
function arrow(slide, x1, y1, x2, y2, color = GREY) {
  slide.addShape(pres.shapes.LINE, {
    x: Math.min(x1, x2), y: Math.min(y1, y2), w: Math.abs(x2 - x1) || 0.001, h: Math.abs(y2 - y1) || 0.001,
    flipH: x2 < x1, flipV: y2 < y1,
    line: { color, width: 2, endArrowType: "triangle" }, objectName: oname("arrow"),
  });
}
function bullets(slide, items, o) {
  slide.addText(items.map((t, k) => ({ text: t, options: { bullet: true, breakLine: k < items.length - 1 } })),
    Object.assign({ fontSize: 14, color: C.text1, paraSpaceAfter: 10, valign: "top", margin: 0, isTextBox: true, objectName: oname("list") }, o));
}
function mono(slide, lines, o) {
  slide.addText(lines.map((t, i) => ({ text: t || " ", options: { breakLine: i < lines.length - 1 } })),
    Object.assign({ fontSize: 12, fontFace: "Courier New", color: "C9D1D9", valign: "top", margin: 0, isTextBox: true, paraSpaceAfter: 4, objectName: oname("code") }, o));
}
const add = (section, master = "CONTENT") => pres.addSlide({ masterName: master, sectionTitle: section });


pres.addSection({ title: "재시작" });
{
  const s = add("재시작");
  s.addText("WAS 를 재시작해도 TV 는 스스로 다시 붙습니다", { placeholder: "title" });
  text(s, "서버는 TV 를 기억하지 않습니다. TV 가 자기 주소로 서버를 다시 찾아옵니다.", { x: 0.6, y: 1.15, w: 12.1, h: 0.4, fontSize: 16, color: MUTE });

  // ── 위: 4단계 흐름 ──
  const steps = [
    ["1", "평소", "TV 가 연결을 열어 두면 서버가 15초마다 화면 데이터를 보냄", C.accent1],
    ["2", "WAS 재시작", "연결이 끊겨도 TV 는 마지막 화면 유지. 45초 넘으면 \"서버 통신 끊김\" 안내", C.accent2],
    ["3", "TV 재접속", "5초 뒤부터 다시 접속 시도. 실패하면 10초, 20초 ... 최대 1분 간격으로 계속", C.accent4],
    ["4", "복구", "서버가 뜨면 접속 즉시 최신 화면을 받고, 다시 15초마다 갱신", C.accent3],
  ];
  const X0 = 0.6, W = 2.85, G = 0.23, Y = 1.7, H = 1.8;
  steps.forEach(([no, t, d, col], i) => {
    const x = X0 + i * (W + G);
    card(s, x, Y, W, H);
    dot(s, x + 0.2, Y + 0.2, 0.55, col, no);
    text(s, t, { x: x + 0.9, y: Y + 0.2, w: W - 1.0, h: 0.55, fontSize: 18, bold: true, valign: "middle" });
    text(s, d, { x: x + 0.2, y: Y + 0.92, w: W - 0.4, h: H - 1.05, fontSize: 13, color: MUTE });
    if (i < 3) arrow(s, x + W + 0.02, Y + H / 2, x + W + G - 0.02, Y + H / 2);
  });

  // ── 가운데: 주소가 정보를 들고 있다 ──
  const ay = 3.7;
  s.addShape(pres.shapes.ROUNDED_RECTANGLE, { x: 0.6, y: ay, w: 12.1, h: 0.95, rectRadius: 0.1, fill: { color: C.text1 }, line: { type: "none" }, objectName: oname("urlbox") });
  s.addText([
    { text: "TV 접속 주소  ", options: { color: "AAB4BF", fontSize: 13 } },
    { text: "https://<안돈 주소>/api/lines/", options: { color: C.background1, fontFace: "Courier New", fontSize: 15 } },
    { text: "GS-03", options: { color: "7EE2A8", fontFace: "Courier New", fontSize: 15, bold: true } },
    { text: "/stream?term=", options: { color: C.background1, fontFace: "Courier New", fontSize: 15 } },
    { text: "TV-GS-03", options: { color: "FFD36E", fontFace: "Courier New", fontSize: 15, bold: true } },
  ], { x: 0.85, y: ay + 0.08, w: 11.6, h: 0.45, margin: 0, isTextBox: true, valign: "middle", objectName: oname("url") });
  s.addText([
    { text: "라인 ID", options: { color: "7EE2A8", bold: true } },
    { text: " 와 ", options: { color: "D5DBE1" } },
    { text: "단말 이름", options: { color: "FFD36E", bold: true } },
    { text: " 이 주소에 들어 있어서, 새로 뜬 서버도 누가 어느 라인을 보는지 바로 압니다. 따로 저장해 둘 TV 정보가 없습니다.", options: { color: "D5DBE1" } },
  ], { x: 0.85, y: ay + 0.5, w: 11.6, h: 0.38, fontSize: 13, margin: 0, isTextBox: true, valign: "middle", objectName: oname("urlnote") });

  // ── 아래: 남는 것 / 잠깐 비는 것 ──
  const by = 4.85, bh = 1.95;
  card(s, 0.6, by, 5.95, bh, "E8F6EE");
  dot(s, 0.8, by + 0.18, 0.4, C.accent1, "✓");
  text(s, "재시작해도 그대로인 것", { x: 1.35, y: by + 0.18, w: 5, h: 0.4, fontSize: 16, bold: true, valign: "middle" });
  bullets(s, [
    "생산 카운트: InfluxDB 에서 다시 읽음 (끊긴 구간도 채움)",
    "Target: 캐시 파일(H2)에 남아 있음",
    "설정: andon.yml 파일 (라인, 교대, 접속 정보)",
  ], { x: 0.85, y: by + 0.68, w: 5.55, h: 1.15, fontSize: 13, paraSpaceAfter: 6 });

  card(s, 6.75, by, 5.95, bh, "FFF6DD");
  dot(s, 6.95, by + 0.18, 0.4, C.accent4, "!");
  text(s, "잠깐 비었다가 다시 채워지는 것", { x: 7.5, y: by + 0.18, w: 5, h: 0.4, fontSize: 16, bold: true, valign: "middle" });
  bullets(s, [
    "/admin 의 연결된 TV 목록: TV 가 다시 붙으면 채워짐",
    "TV 화면: 마지막 화면 유지, 복구되면 바로 최신으로",
    "멈추는 것은 재시작 동안의 갱신뿐 (보통 수십 초)",
  ], { x: 7.0, y: by + 0.68, w: 5.55, h: 1.15, fontSize: 13, paraSpaceAfter: 6 });

  s.addNotes("SSE 연결은 서버 메모리에만 있어서 WAS 를 재시작하면 모두 끊깁니다. 대신 TV 화면(line.html)이 접속 주소에 라인 ID 와 단말 이름을 넣어 스스로 다시 접속하므로 서버가 클라이언트 정보를 보관할 필요가 없습니다. "
    + "Apache 뒤에서는 재시작 중 Apache 가 503 을 돌려주는데, 브라우저 EventSource 는 이런 오류 응답을 받으면 재접속을 멈춥니다. 그래서 화면에서 직접 5초부터 최대 1분 간격으로 다시 연결하도록 했습니다 (2026-12-17 수정, 재시작 후 20초 안에 재접속 시험 확인). "
    + "생산 카운트는 InfluxDB 에서 최근 약 24시간치를 다시 읽고, Target 은 H2 캐시 파일에 남아 있습니다.");
}

(async () => {
  await pres.writeFile({ fileName: "restart.pptx" });
  await applyTheme("restart.pptx", THEME);
  console.log("done");
})();
