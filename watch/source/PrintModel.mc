import Toybox.Application;
import Toybox.Attention;
import Toybox.Background;
import Toybox.Communications;
import Toybox.Lang;
import Toybox.Time;
import Toybox.Timer;
import Toybox.WatchUi;

// Enregistre un message du téléphone, avec l'heure réelle des données.
(:background)
function saveState(d) as Void {
    var age = d["age"];
    Application.Storage.setValue("last", d);
    Application.Storage.setValue("at", Time.now().value() - (age == null ? 0 : age));
    var state = d["state"];
    scheduleRead(state != null && !state.equals("idle") && !state.equals("finished"));
}

// Page servie par l'app Android sur le téléphone (StateServer).
(:background)
const STATE_URL = "http://127.0.0.1:47165/state";

// Lit l'état sur le téléphone, à travers Garmin Connect.
(:background)
function readState(callback) as Void {
    Communications.makeWebRequest(STATE_URL, null, {
        :method => Communications.HTTP_REQUEST_METHOD_GET,
        :responseType => Communications.HTTP_RESPONSE_CONTENT_TYPE_JSON
    }, callback);
}

// Lecture régulière, app fermée : toutes les 5 min pendant une impression, sinon toutes les 30 min.
(:background)
function scheduleRead(active) as Void {
    var seconds = active ? 300 : 1800;
    var current = Background.getTemporalEventRegisteredTime();
    if (current instanceof Time.Duration && current.value() == seconds) {
        return;
    }
    Background.registerForTemporalEvent(new Time.Duration(seconds));
}

// État de l'impression. Le téléphone envoie toujours un message complet :
//   state   "idle" | "printing" | "paused" | "error" | "finished"
//   pct     0..100
//   left    minutes restantes
//   layer / layers, nozzle / bed (°C)
//   problem texte court du problème, "" sinon
//   job     nom de l'impression
//   age     secondes écoulées depuis le dernier message de l'imprimante
// Pour ajouter une donnée : PrintState.toWatch() côté Android, puis apply() ici.
class PrintModel {
    const PAGES = 2;

    var state = "idle";
    var pct = 0;
    var left = 0;
    var layer = 0;
    var layers = 0;
    var nozzle = 0;
    var bed = 0;
    var problem = "";
    var job = "";

    var at = null;       // heure des données (secondes), null si rien reçu
    var page = 0;
    var demo = false;

    private var _timer;
    private var _tick = 0;
    private var _readingSince = null;

    function initialize() {
        _timer = new Timer.Timer();
        load();
    }

    // Dernier état connu, y compris reçu pendant que l'app était fermée.
    function load() as Void {
        var last = Application.Storage.getValue("last");
        if (last != null && !demo) {
            at = Application.Storage.getValue("at");
            apply(last);
        }
    }

    // Message reçu pendant que l'app est ouverte.
    function receive(d) as Void {
        var before = state;
        var problemBefore = problem;
        saveState(d);
        if (demo) {
            return;
        }
        at = Application.Storage.getValue("at");
        apply(d);
        alert(before, problemBefore);
    }

    private function apply(d) as Void {
        state = get(d, "state", "idle");
        pct = get(d, "pct", 0);
        left = get(d, "left", 0);
        layer = get(d, "layer", 0);
        layers = get(d, "layers", 0);
        nozzle = get(d, "nozzle", 0);
        bed = get(d, "bed", 0);
        problem = get(d, "problem", "");
        job = get(d, "job", "");
        WatchUi.requestUpdate();
    }

    private function get(d, key, fallback) {
        var value = d[key];
        return value == null ? fallback : value;
    }

    function changePage(step) as Void {
        page = (page + step + PAGES) % PAGES;
        WatchUi.requestUpdate();
    }

    // Lit l'état actuel sur le téléphone.
    function requestRefresh() as Void {
        var now = Time.now().value();
        // Une lecture reste parfois sans réponse : elle ne bloque pas les suivantes.
        if (demo || (_readingSince != null && now - _readingSince < 20)) {
            return;
        }
        _readingSince = now;
        readState(method(:onRead));
    }

    function onRead(code as Number, data as Dictionary or String or Null) as Void {
        _readingSince = null;
        if (code == 200 && data instanceof Lang.Dictionary) {
            receive(data);
        } else {
            // Lecture impossible : on demande au téléphone d'envoyer un message.
            Communications.transmit("refresh", null, new SilentListener());
        }
    }

    // Début : 1 vibration. Fin : 2. Pause ou problème : 3 longues.
    private function alert(before, problemBefore) as Void {
        var count = 0;
        var length = 300;
        var newProblem = problem.length() > 0 && !problem.equals(problemBefore);
        if (newProblem) {
            count = 3;
            length = 700;
        } else if (state.equals(before)) {
            return;
        } else if (state.equals("printing")) {
            count = 1;
        } else if (state.equals("finished")) {
            count = 2;
        } else if (state.equals("paused")) {
            count = 3;
            length = 700;
        }
        if (count == 0 || !(Attention has :vibrate)) {
            return;
        }
        var pattern = [];
        for (var i = 0; i < count; i++) {
            pattern.add(new Attention.VibeProfile(100, length));
            pattern.add(new Attention.VibeProfile(0, 200));
        }
        Attention.vibrate(pattern);
    }

    // --- Démo : problème de filament à 45 %, puis reprise et fin ---

    function toggleDemo() as Void {
        if (demo) {
            stopDemo();
        } else {
            demo = true;
            _tick = 0;
            _timer.start(method(:onDemoTick), 500, true);
        }
        WatchUi.requestUpdate();
    }

    function stopDemo() as Void {
        if (demo) {
            _timer.stop();
            demo = false;
            apply({});
            load();
        }
    }

    function onDemoTick() as Void {
        var before = state;
        var problemBefore = problem;
        var p = _tick;
        var s = "printing";
        var text = "";
        if (_tick >= 45 && _tick < 57) {
            p = 45;
            s = "error";
            text = WatchUi.loadResource(Rez.Strings.DemoProblem);
        } else if (_tick >= 57) {
            p = _tick - 12;
        }
        if (p >= 100) {
            p = 100;
            s = "finished";
            _timer.stop();
        }
        at = Time.now().value();
        apply({
            "state" => s, "pct" => p, "left" => (100 - p) * 9 / 10,
            "layer" => p * 2, "layers" => 200, "nozzle" => 220, "bed" => 65,
            "problem" => text, "job" => WatchUi.loadResource(Rez.Strings.DemoJob)
        });
        alert(before, problemBefore);
        _tick++;
    }
}

// Si le téléphone est absent, on garde simplement le dernier état connu.
class SilentListener extends Communications.ConnectionListener {
    function initialize() {
        ConnectionListener.initialize();
    }

    function onComplete() {
    }

    function onError() {
    }
}
