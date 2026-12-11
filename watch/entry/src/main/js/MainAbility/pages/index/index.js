// Svitlo main screen: renders from cache instantly, asks the WristHub phone app for fresh data.
import { createHubLink } from '../../common/hublink.js';
import { refresh, needsRefresh, loadCache, saveCache, adopt, CACHE_KEY, TIMER_MS } from '../../common/sync.js';
import { buildView, COLORS } from '../../common/view.js';
import { createClient, timer, loadRaw, saveRaw } from '../../common/platform.js';

var REPLY_TIMEOUT_MS = 30000; // > hub worst case (connect 8 s + read 12 s + BLE)
var MINUTE_MS = 60 * 1000;
var CX = 204, CY = 180, R = 148, RING_W = 22;
var BULBS = { on: '/common/images/bulb_on.png', off: '/common/images/bulb_off.png', unknown: '/common/images/bulb_unknown.png' };
var STATE_TONE = {};
STATE_TONE[COLORS.on] = 'on';
STATE_TONE[COLORS.off] = 'off';

export default {
    data: {
        stateText: '',
        stateTone: 'neutral',
        line1: '',
        line2: '',
        line2Warn: false,
        bulbSrc: '',
        showBulb: false
    },
    onInit() {
        var self = this;
        this.cache = { settings: null, schedule: null, fetchedAt: null };
        this.dayOffset = 0;
        this.lastError = null;
        this.client = createClient();
        this.link = createHubLink(this.client, timer, REPLY_TIMEOUT_MS);
        loadRaw(CACHE_KEY, function (raw) {
            self.cache = loadCache(raw);
            self.redraw();
            self.maybeRefresh();
        });
    },
    onShow() {
        var self = this;
        this.redraw();
        this.maybeRefresh();
        this.minuteTimer = setInterval(function () { self.redraw(); }, MINUTE_MS);
        this.hourTimer = setInterval(function () { self.doRefresh(); }, TIMER_MS);
    },
    onHide() {
        clearInterval(this.minuteTimer);
        clearInterval(this.hourTimer);
    },
    onDestroy() {
        clearInterval(this.minuteTimer);
        clearInterval(this.hourTimer);
        if (this.client) this.client.close();
    },
    maybeRefresh() {
        if (needsRefresh(this.cache, Date.now())) this.doRefresh();
    },
    doRefresh() {
        var self = this;
        if (!this.cache.schedule) {
            this.lastError = 'loading';
            this.redraw();
        }
        refresh(this.cache, {
            hubRefresh: function (onReply, onError) {
                self.link.request('svitlo', 'svitlo.refresh', {}, onReply, onError);
            }
        }, function (cache, err) {
            self.lastError = err;
            var next = adopt(self.cache, cache, err);
            if (next !== self.cache) {
                self.cache = next;
                saveRaw(CACHE_KEY, saveCache(next));
            }
            self.redraw();
        });
    },
    onSwipe(e) {
        if (e.direction === 'up' || e.direction === 'down') {
            this.dayOffset = this.dayOffset ? 0 : 1;
            this.redraw();
        }
    },
    // Not "render": the lite loader overwrites options.render with the template function.
    redraw() {
        var now = new Date();
        var v = buildView(this.cache, now, this.dayOffset, this.lastError);
        this.stateText = v.stateText;
        this.stateTone = STATE_TONE[v.stateColor] || 'neutral';
        this.line1 = v.line1;
        this.line2 = v.line2;
        this.line2Warn = v.line2Color === COLORS.warn;
        this.showBulb = v.bulb !== 'none';
        this.bulbSrc = BULBS[v.bulb] || '';
        this.drawRing(v);
    },
    drawRing(v) {
        var el = this.$refs && this.$refs.ring;
        if (!el) return;
        var ctx = el.getContext('2d');
        ctx.fillStyle = '#000000';
        ctx.fillRect(0, 0, 408, 360);
        ctx.lineWidth = RING_W;
        ctx.strokeStyle = v.track;
        ctx.beginPath();
        ctx.arc(CX, CY, R, 0, 2 * Math.PI);
        ctx.stroke();
        for (var i = 0; i < v.arcs.length; i++) {
            ctx.strokeStyle = v.arcs[i].color;
            ctx.beginPath();
            ctx.arc(CX, CY, R, v.arcs[i].start, v.arcs[i].end);
            ctx.stroke();
        }
        if (v.now !== null) {
            var x = CX + R * Math.cos(v.now), y = CY + R * Math.sin(v.now);
            ctx.strokeStyle = '#000000';
            ctx.lineWidth = 15;
            ctx.beginPath();
            ctx.arc(x, y, 7.5, 0, 2 * Math.PI);
            ctx.stroke();
            ctx.strokeStyle = '#FFFFFF';
            ctx.lineWidth = 10;
            ctx.beginPath();
            ctx.arc(x, y, 5, 0, 2 * Math.PI);
            ctx.stroke();
        }
    }
};
