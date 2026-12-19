// «Бокси» on the watch: the phone widget's ring, from the WristHub hub. Cached reply first, fresh one on every show.
import { createHubLink } from '../../common/hublink.js';
import { buildBoxes, nextIndex, footer, COLORS } from '../../common/boxview.js';
import { createClient, timer, loadRaw, saveRaw } from '../../common/platform.js';

var CACHE_KEY = 'boxes.cache';
var REPLY_TIMEOUT_MS = 15000;
var CX = 180, CY = 180, R = 150, RING_W = 40;
var TONE = {};
TONE[COLORS.text] = 'text';
TONE[COLORS.accent] = 'accent';
TONE[COLORS.ok] = 'ok';
TONE[COLORS.muted] = 'muted';

export default {
    data: { center: '', tone: 'muted', sub: '', nav: '', updated: '', updatedWarn: false },
    onInit() {
        var self = this;
        this.reply = null;
        this.at = null; // when the reply came (watch clock)
        this.index = 0;
        this.problem = '';
        this.client = createClient();
        this.link = createHubLink(this.client, timer, REPLY_TIMEOUT_MS);
        loadRaw(CACHE_KEY, function (raw) {
            if (raw && !self.reply) {
                try {
                    var c = JSON.parse(raw);
                    self.reply = c && c.reply ? c.reply : c; // the first build cached the bare reply
                    self.at = c && typeof c.at === 'number' ? c.at : null;
                } catch (e) { self.reply = null; }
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
        this.link.request('boxes', 'boxes.state', {}, function (reply) {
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
        var v = buildBoxes(this.reply, this.index);
        this.index = nextIndex(v.index, v.count, e.direction);
        this.redraw();
    },
    // Not "render": the lite loader overwrites options.render with the template function.
    redraw() {
        var v = buildBoxes(this.reply, this.index);
        this.index = v.index;
        this.center = v.center;
        this.tone = TONE[v.centerColor] || 'muted';
        this.sub = v.sub;
        this.nav = v.count > 1 ? (v.index > 0 ? '‹ ' : '') + (v.index + 1) + ' / ' + v.count + (v.index < v.count - 1 ? ' ›' : '') : '';
        var f = footer(this.at, new Date(), this.problem);
        this.updated = f.text;
        this.updatedWarn = f.warn;
        this.drawRing(v);
    },
    drawRing(v) {
        var el = this.$refs && this.$refs.ring;
        if (!el) return;
        var ctx = el.getContext('2d');
        ctx.fillStyle = '#000000';
        ctx.fillRect(0, 0, 360, 360);
        ctx.lineWidth = RING_W;
        if (v.segments.length === 0) {
            ctx.strokeStyle = COLORS.track;
            ctx.beginPath();
            ctx.arc(CX, CY, R, 0, 2 * Math.PI);
            ctx.stroke();
            return;
        }
        for (var i = 0; i < v.segments.length; i++) {
            var s = v.segments[i];
            ctx.strokeStyle = s.color;
            for (var k = 0; k < s.arcs.length; k++) {
                ctx.beginPath();
                ctx.arc(CX, CY, R, s.arcs[k][0], s.arcs[k][1]);
                ctx.stroke();
            }
        }
        if (v.check) {
            ctx.strokeStyle = COLORS.ok;
            ctx.lineWidth = 16;
            ctx.beginPath();
            ctx.moveTo(CX - 46, CY - 6);
            ctx.lineTo(CX - 12, CY + 30);
            ctx.lineTo(CX + 50, CY - 40);
            ctx.stroke();
        }
        // The lite canvas ignores textAlign and places text from its top-left corner: centre each number by hand
        // (a digit at 28px is ~16px wide and ~28px tall).
        ctx.fillStyle = '#14161A';
        ctx.font = '28px';
        for (var j = 0; j < v.segments.length; j++) {
            var t = v.segments[j];
            if (t.label) ctx.fillText(t.label, CX + R * Math.cos(t.mid) - 8 * t.label.length, CY + R * Math.sin(t.mid) - 14);
        }
    }
};
