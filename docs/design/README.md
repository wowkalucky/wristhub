# Дизайни Світла / WristHub

- Полотно (живе, редаговане): https://claude.ai/artifact/2mfjK92p8x49bb89Kn1KqK — затверджено власником 2026-12-10.
- `canvas/` — копія файлів полотна: `Main.dc.html` (5 станів годинника), `Watch.dc.html` (компонент екрана 408×480 з усіма розмірами й кольорами), `Hub.dc.html` (головний екран WristHub на телефоні), `canvas.json` (розкладка).
- `svg/` — вихідники лампочки (`on`, `off`, `unknown`) та іконки застосунку (`icon`) + PNG-прев'ю. З них згенеровано `watch/entry/src/main/js/MainAbility/common/images/bulb_*.png` і `watch/entry/src/main/resources/base/media/icon*.png` (`rsvg-convert`).

Ключові значення (див. також `watch/.../common/view.js` → `COLORS`): відключення `#FF7A1A`, минуле `#7A4A2A`, застаріле `#3A4048`, лампочка `#FFC940`, «немає світла» `#FF9A52`, кільце r=148 / товщина 22 з центром (204,188) на екрані 408×480.
