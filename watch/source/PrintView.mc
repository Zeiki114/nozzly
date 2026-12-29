import Toybox.Application;
import Toybox.Graphics;
import Toybox.Lang;
import Toybox.Time;
import Toybox.Time.Gregorian;
import Toybox.Timer;
import Toybox.WatchUi;

class PrintView extends WatchUi.View {
    private const CENTER = Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER;
    private const LEFT = Graphics.TEXT_JUSTIFY_LEFT | Graphics.TEXT_JUSTIFY_VCENTER;

    private const ACCENT = 0x00AE42;
    private const OLD_MINUTES = 15;

    private var _m;
    private var _clock;
    private var _ticks = 0;

    function initialize(model) {
        View.initialize();
        _m = model;
        _clock = new Timer.Timer();
    }

    // Tient à jour l'âge des données et signale au téléphone que l'app est ouverte.
    function onShow() {
        _clock.start(method(:onClock), 30000, true);
    }

    function onHide() {
        _clock.stop();
    }

    function onClock() as Void {
        _ticks++;
        if (_ticks % 2 == 0) {
            _m.requestRefresh();
        }
        WatchUi.requestUpdate();
    }

    function onUpdate(dc) {
        dc.setColor(Graphics.COLOR_WHITE, Graphics.COLOR_BLACK);
        dc.clear();
        if (dc has :setAntiAlias) { dc.setAntiAlias(true); }

        if (_m.page == 1) {
            drawDetails(dc);
        } else if (_m.state.equals("idle")) {
            drawIdle(dc);
        } else {
            drawProgress(dc);
        }
    }

    private function drawIdle(dc) {
        if (_m.problem.length() > 0) {
            text(dc, 40, Graphics.FONT_SMALL, Graphics.COLOR_ORANGE, _m.problem);
        } else {
            text(dc, 40, Graphics.FONT_SMALL, Graphics.COLOR_WHITE,
                str(_m.at == null ? Rez.Strings.Waiting : Rez.Strings.NoPrint));
        }
        text(dc, 54, Graphics.FONT_XTINY, Graphics.COLOR_LT_GRAY, str(Rez.Strings.HintRefresh));
        text(dc, 63, Graphics.FONT_XTINY, Graphics.COLOR_LT_GRAY, str(Rez.Strings.HintDemo));
    }

    // Page 1 : progression.
    private function drawProgress(dc) {
        var w = dc.getWidth();
        var h = dc.getHeight();
        var color = stateColor();
        drawRing(dc, w / 2, h / 2, w / 2 - 14, color);

        text(dc, 21, Graphics.FONT_XTINY, color, str(_m.demo ? Rez.Strings.Demo : stateLabel()));

        var number = _m.pct.toString();
        var numberW = dc.getTextWidthInPixels(number, Graphics.FONT_NUMBER_MEDIUM);
        text(dc, 42, Graphics.FONT_NUMBER_MEDIUM, Graphics.COLOR_WHITE, number);
        dc.drawText(w / 2 + numberW / 2 + 6, h * 42 / 100, Graphics.FONT_SMALL, "%", LEFT);

        if (_m.problem.length() > 0) {
            text(dc, 62, Graphics.FONT_TINY, color, _m.problem);
        } else if (_m.state.equals("finished")) {
            text(dc, 62, Graphics.FONT_TINY, Graphics.COLOR_WHITE, str(Rez.Strings.Ready));
        } else if (_m.pct == 0 && _m.left == 0) {
            text(dc, 62, Graphics.FONT_TINY, Graphics.COLOR_WHITE, str(Rez.Strings.Preparing));
        } else {
            text(dc, 62, Graphics.FONT_TINY, Graphics.COLOR_WHITE, fmt(Rez.Strings.Remaining, [duration(remaining())]));
            if (_m.state.equals("printing")) {
                text(dc, 73, Graphics.FONT_XTINY, Graphics.COLOR_LT_GRAY, fmt(Rez.Strings.EndsAt, [endTime()]));
            }
        }
        // Pendant une impression, le téléphone envoie l'état au moins toutes les 10 min.
        if (!_m.state.equals("finished") && ageMinutes() >= OLD_MINUTES) {
            text(dc, 82, Graphics.FONT_XTINY, Graphics.COLOR_ORANGE, fmt(Rez.Strings.Ago, [duration(ageMinutes())]));
        }
    }

    // Page 2 : détails.
    private function drawDetails(dc) {
        var name = _m.job.length() > 0 ? _m.job : str(Rez.Strings.DefaultJob);
        if (name.length() > 18) {
            name = name.substring(0, 17) + "…";
        }
        text(dc, 24, Graphics.FONT_XTINY, ACCENT, name);
        text(dc, 38, Graphics.FONT_TINY, Graphics.COLOR_WHITE, fmt(Rez.Strings.Layer, [_m.layer, _m.layers]));
        text(dc, 50, Graphics.FONT_TINY, Graphics.COLOR_WHITE, fmt(Rez.Strings.Nozzle, [_m.nozzle]));
        text(dc, 62, Graphics.FONT_TINY, Graphics.COLOR_WHITE, fmt(Rez.Strings.Bed, [_m.bed]));
        text(dc, 76, Graphics.FONT_XTINY, Graphics.COLOR_LT_GRAY,
            _m.at == null ? str(Rez.Strings.NoData) : fmt(Rez.Strings.ReceivedAgo, [duration(ageMinutes())]));
    }

    // Texte centré, à [percent] % de la hauteur de l'écran.
    private function text(dc, percent, font, color, value) {
        dc.setColor(color, Graphics.COLOR_TRANSPARENT);
        dc.drawText(dc.getWidth() / 2, dc.getHeight() * percent / 100, font, value, CENTER);
    }

    private function drawRing(dc, cx, cy, r, color) {
        dc.setPenWidth(14);
        dc.setColor(Graphics.COLOR_DK_GRAY, Graphics.COLOR_TRANSPARENT);
        dc.drawCircle(cx, cy, r);
        dc.setColor(color, Graphics.COLOR_TRANSPARENT);
        if (_m.pct >= 100) {
            dc.drawCircle(cx, cy, r);
        } else if (_m.pct > 0) {
            var end = 90 - _m.pct * 360 / 100;
            if (end < 0) { end += 360; }
            dc.drawArc(cx, cy, r, Graphics.ARC_CLOCKWISE, 90, end);
        }
        dc.setPenWidth(1);
    }

    private function stateColor() {
        if (_m.state.equals("error")) { return Graphics.COLOR_RED; }
        if (_m.state.equals("paused") || _m.problem.length() > 0) { return Graphics.COLOR_ORANGE; }
        if (_m.state.equals("finished")) { return Graphics.COLOR_GREEN; }
        return ACCENT;
    }

    private function stateLabel() {
        if (_m.state.equals("error")) { return Rez.Strings.Error; }
        if (_m.state.equals("paused")) { return Rez.Strings.Paused; }
        if (_m.state.equals("finished")) { return Rez.Strings.Finished; }
        return Rez.Strings.Printing;
    }

    private function str(id) {
        return WatchUi.loadResource(id);
    }

    private function fmt(id, values) {
        return Lang.format(str(id), values);
    }

    private function ageMinutes() {
        return _m.at == null ? 0 : (Time.now().value() - _m.at) / 60;
    }

    // Temps restant, corrigé de l'âge des données.
    private function remaining() {
        var left = _m.state.equals("printing") ? _m.left - ageMinutes() : _m.left;
        return left < 0 ? 0 : left;
    }

    // Calculée depuis l'heure des données, pour rester juste si elles datent un peu.
    private function endTime() {
        var end = new Time.Moment(_m.at + _m.left * 60);
        var t = Gregorian.info(end, Time.FORMAT_SHORT);
        return t.hour + ":" + t.min.format("%02d");
    }

    private function duration(min) {
        if (min < 60) { return min + " min"; }
        return (min / 60) + " h " + (min % 60).format("%02d");
    }
}

// Aperçu dans la liste des widgets : dernier état reçu, même app fermée.
(:glance)
class PrintGlance extends WatchUi.GlanceView {
    function initialize() {
        GlanceView.initialize();
    }

    function onUpdate(dc) {
        var last = Application.Storage.getValue("last");
        var line = WatchUi.loadResource(Rez.Strings.GlanceWaiting);
        if (last != null) {
            var state = last["state"];
            var pct = last["pct"];
            var at = Application.Storage.getValue("at");
            var age = at == null ? 0 : (Time.now().value() - at) / 60;
            if ("finished".equals(state)) {
                line = WatchUi.loadResource(Rez.Strings.GlanceFinished);
            } else if ("idle".equals(state)) {
                // Rien en cours : on garde "En attente".
            } else if (age >= 15) {
                line = Lang.format(WatchUi.loadResource(Rez.Strings.GlanceOld), [pct]);
            } else if ("printing".equals(state)) {
                var minutes = last["left"] - age;
                line = pct + " % - " + (minutes < 0 ? 0 : minutes) + " min";
            } else if ("paused".equals(state)) {
                line = Lang.format(WatchUi.loadResource(Rez.Strings.GlancePaused), [pct]);
            } else {
                line = Lang.format(WatchUi.loadResource(Rez.Strings.GlanceError), [pct]);
            }
        }
        var left = Graphics.TEXT_JUSTIFY_LEFT | Graphics.TEXT_JUSTIFY_VCENTER;
        dc.setColor(Graphics.COLOR_WHITE, Graphics.COLOR_TRANSPARENT);
        dc.drawText(0, dc.getHeight() * 30 / 100, Graphics.FONT_GLANCE, "Nozzly", left);
        dc.drawText(0, dc.getHeight() * 70 / 100, Graphics.FONT_GLANCE, line, left);
    }
}
