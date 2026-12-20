// «Ремонти» on the watch: home (stages ring, forecast per m², $ total, end date); swipe ← stages, → money, ↑ time, ↓ next,
// the opposite swipe back. Cached reply first, fresh one on every show. Fixed text slots only (see buildview.js).
import { createHubLink } from '../../common/hublink.js';
import { buildPage, go, footer, COLORS } from '../../common/buildview.js';
import { createClient, timer, loadRaw, saveRaw } from '../../common/platform.js';

var CACHE_KEY = 'remonty.cache';
var REPLY_TIMEOUT_MS = 15000;
var CX = 204, CY = 200, R_OUT = 159, R_IN = 141, LANE = 16;

export default {
    // No if/show in the template: the lite engine crashes or skips updates when elements come and go. Colour variants are
    // separate texts that are always there, only one of them holding the text.
    data: { a: '', bText: '', bOk: '', bOver: '', c: '', d: '', e: '', r0h: '', r0s: '', r1h: '', r1s: '', r2h: '', r2s: '', updatedText: '', updatedWarnText: '' },
    onInit() {
        var self = this;
        this.page = 'home';
        this.reply = null;
        this.at = null;
        this.problem = '';
        this.client = createClient();
        this.link = createHubLink(this.client, timer, REPLY_TIMEOUT_MS);
        loadRaw(CACHE_KEY, function (raw) {
            if (raw && !self.reply) {
                try { var c = JSON.parse(raw); self.reply = c.reply || null; self.at = typeof c.at === 'number' ? c.at : null; } catch (e) { self.reply = null; }
            }
            self.redraw();
        });
    },
    onShow() {
        this.redraw();
        this.ask();
    },
    onDestroy() {
        if (this.client) this.client.close();
    },
    ask() {
        var self = this;
        this.link.request('remonty', 'remonty.state', {}, function (reply) {
            if (!reply || reply.error) { self.problem = 'хаб: ' + ((reply && reply.error) || 'немає відповіді'); self.redraw(); return; }
            self.reply = reply;
            self.at = Date.now();
            self.problem = '';
            saveRaw(CACHE_KEY, JSON.stringify({ reply: reply, at: self.at }));
            self.redraw();
        }, function () {
            self.problem = 'немає зв\'язку';
            self.redraw();
        });
    },
    onSwipe(e) {
        var to = go(this.page, e.direction);
        if (to === this.page) return;
        this.page = to;
        this.redraw();
    },
    // Not "render": the lite loader overwrites options.render with the template function.
    redraw() {
        var v = buildPage(this.reply, this.page);
        var tone = v.frame ? (v.over ? 'over' : 'ok') : 'text';
        this.a = v.a;
        this.bText = tone === 'text' ? v.b : ''; this.bOk = tone === 'ok' ? v.b : ''; this.bOver = tone === 'over' ? v.b : ''; this.c = v.c; this.d = v.d; this.e = v.e;
        this.r0h = v.rows[0][0]; this.r0s = v.rows[0][1];
        this.r1h = v.rows[1][0]; this.r1s = v.rows[1][1];
        this.r2h = v.rows[2][0]; this.r2s = v.rows[2][1];
        // A drawing failure must not blank the page: the texts stay, the footer says what broke.
        var broke = '';
        try { this.draw(v); } catch (err) { broke = 'малювання: ' + (err && err.message ? err.message : err); }
        var f = footer(this.at, new Date(), this.problem || broke, this.reply && !this.reply.off ? this.reply.o : '');
        this.updatedText = f.warn ? '' : f.text;
        this.updatedWarnText = f.warn ? f.text : '';
    },
    draw(v) {
        var el = this.$refs && this.$refs.pic;
        if (!el) return;
        var ctx = el.getContext('2d');
        ctx.fillStyle = '#000000';
        ctx.fillRect(0, 0, 408, 410);
        if (v.ring) {
            // Two lanes per stage: outside — progress (orange), inside — paid (green), over a dark track.
            ctx.lineWidth = LANE;
            if (v.ring.length === 0) {
                ctx.strokeStyle = COLORS.track;
                ctx.beginPath(); ctx.arc(CX, CY, R_OUT, 0, 2 * Math.PI); ctx.stroke();
                ctx.beginPath(); ctx.arc(CX, CY, R_IN, 0, 2 * Math.PI); ctx.stroke();
            }
            for (var i = 0; i < v.ring.length; i++) {
                this.arcs(ctx, R_OUT, v.ring[i].track, COLORS.track); this.arcs(ctx, R_IN, v.ring[i].track, COLORS.track);
                this.arcs(ctx, R_OUT, v.ring[i].progress, COLORS.accent); this.arcs(ctx, R_IN, v.ring[i].paid, COLORS.ok);
            }
        }
        if (v.frame && v.b) {
            // The total's frame: four lines (no strokeRect on the lite canvas), green within the budget, orange over it.
            ctx.strokeStyle = v.over ? COLORS.accent : COLORS.ok; ctx.lineWidth = 3;
            ctx.beginPath(); ctx.moveTo(66, 164); ctx.lineTo(342, 164); ctx.lineTo(342, 236); ctx.lineTo(66, 236); ctx.lineTo(66, 164); ctx.stroke();
        }
        if (v.bar) this.bar(ctx, 352, [[v.bar[0], COLORS.ok], [v.bar[1], COLORS.accent], [v.bar[2], COLORS.grey]]);
        if (v.share >= 0) this.bar(ctx, 148, [[v.share, v.share >= 1 ? COLORS.ok : COLORS.accent]]);
        if (v.icons) {
            // Where each swipe leads, sitting on the ring: ← time, → money.
            this.badge(ctx, 54, 200, 3.1416); this.hourglass(ctx, 54, 200);
            this.badge(ctx, 354, 200, 0); this.hryvnia(ctx, 354, 200);
        }
        if (v.back === 'right') this.house(ctx, 386, 200);
        if (v.back === 'left') this.house(ctx, 22, 200);
        if (v.back === 'down') this.house(ctx, 204, 382);
        if (v.back === 'up') this.house(ctx, 204, 26);
    },
    bar(ctx, y, parts) {
        var x = 44, w = 320, h = 18;
        ctx.fillStyle = COLORS.track; ctx.fillRect(x, y, w, h);
        for (var j = 0; j < parts.length; j++) {
            var bw = Math.round(w * Math.max(0, Math.min(1, parts[j][0])));
            if (bw <= 0) continue;
            ctx.fillStyle = parts[j][1]; ctx.fillRect(x, y, Math.min(bw, 44 + w - x), h);
            x += bw;
        }
    },
    arcs(ctx, r, list, color) {
        ctx.strokeStyle = color;
        for (var k = 0; k < list.length; k++) { ctx.beginPath(); ctx.arc(CX, CY, r, list[k][0], list[k][1]); ctx.stroke(); }
    },
    // Icons are drawn — the lite font has few symbols.
    // A badge sitting on the ring: the ring is cut black around it (arcs only — they are known to draw), then a circle.
    badge(ctx, x, y, angle) {
        ctx.lineWidth = LANE + 4; ctx.strokeStyle = '#000000';
        var w = 0.26, a = angle - w, b = angle + w;
        var parts = a < 0 ? [[a + 2 * Math.PI, 2 * Math.PI], [0, b]] : [[a, b]];
        for (var i = 0; i < parts.length; i++) {
            ctx.beginPath(); ctx.arc(CX, CY, R_OUT, parts[i][0], parts[i][1]); ctx.stroke();
            ctx.beginPath(); ctx.arc(CX, CY, R_IN, parts[i][0], parts[i][1]); ctx.stroke();
        }
        ctx.strokeStyle = COLORS.muted; ctx.lineWidth = 3;
        ctx.beginPath(); ctx.arc(x, y, 33, 0, 2 * Math.PI); ctx.stroke();
    },
    hourglass(ctx, x, y) {
        ctx.strokeStyle = COLORS.text; ctx.lineWidth = 4;
        ctx.beginPath(); ctx.moveTo(x - 13, y - 18); ctx.lineTo(x + 13, y - 18); ctx.lineTo(x - 13, y + 18); ctx.lineTo(x + 13, y + 18); ctx.lineTo(x - 13, y - 18); ctx.stroke();
    },
    cycle(ctx, x, y) {
        ctx.strokeStyle = COLORS.text; ctx.lineWidth = 4;
        ctx.beginPath(); ctx.arc(x, y, 16, 3.6, 5.9); ctx.stroke();
        ctx.beginPath(); ctx.arc(x, y, 16, 0.5, 2.8); ctx.stroke();
        ctx.beginPath(); ctx.moveTo(x + 15, y - 15); ctx.lineTo(x + 16, y - 5); ctx.lineTo(x + 6, y - 6); ctx.stroke();
        ctx.beginPath(); ctx.moveTo(x - 15, y + 15); ctx.lineTo(x - 16, y + 5); ctx.lineTo(x - 6, y + 6); ctx.stroke();
    },
    hryvnia(ctx, x, y) {
        // ₴: a «2»-like top, a diagonal, an «S»-like bottom, two bars.
        ctx.strokeStyle = COLORS.text; ctx.lineWidth = 4;
        ctx.beginPath(); ctx.arc(x, y - 9, 9, 3.4, 6.28); ctx.stroke();
        ctx.beginPath(); ctx.moveTo(x + 9, y - 9); ctx.lineTo(x - 9, y + 9); ctx.stroke();
        ctx.beginPath(); ctx.arc(x, y + 9, 9, 0.01, 3.0); ctx.stroke();
        ctx.beginPath(); ctx.moveTo(x - 13, y - 3); ctx.lineTo(x + 13, y - 3); ctx.moveTo(x - 13, y + 4); ctx.lineTo(x + 13, y + 4); ctx.stroke();
    },
    list(ctx, x, y) {
        ctx.fillStyle = COLORS.text;
        for (var i = 0; i < 3; i++) { ctx.fillRect(x - 18, y - 13 + i * 11, 6, 6); ctx.fillRect(x - 8, y - 13 + i * 11, 26, 6); }
    },
    house(ctx, x, y) {
        ctx.strokeStyle = COLORS.muted; ctx.lineWidth = 3;
        ctx.beginPath(); ctx.moveTo(x - 11, y); ctx.lineTo(x, y - 11); ctx.lineTo(x + 11, y); ctx.stroke();
        ctx.beginPath(); ctx.moveTo(x - 8, y - 2); ctx.lineTo(x - 8, y + 10); ctx.lineTo(x + 8, y + 10); ctx.lineTo(x + 8, y - 2); ctx.stroke();
    }
};
