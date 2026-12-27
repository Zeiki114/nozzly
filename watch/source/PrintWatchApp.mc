import Toybox.Application;
import Toybox.Background;
import Toybox.Communications;
import Toybox.Lang;
import Toybox.System;
import Toybox.Time;
import Toybox.WatchUi;

(:background, :glance)
class PrintWatchApp extends Application.AppBase {
    private var _model = null;
    private var _hasScreen = false;

    function initialize() {
        AppBase.initialize();
    }

    function getInitialView() {
        _hasScreen = true;
        _model = new PrintModel();
        // App ouverte : messages reçus directement.
        Communications.registerForPhoneAppMessages(method(:onPhoneMessage));
        // App fermée : messages reçus par PrintBackground.
        Background.registerForPhoneAppMessageEvent();
        _model.requestRefresh();
        return [new PrintView(_model), new PrintDelegate(_model)];
    }

    function getGlanceView() {
        _hasScreen = true;
        return [new PrintGlance()];
    }

    function getServiceDelegate() {
        return [new PrintBackground()];
    }

    function onPhoneMessage(msg as Communications.PhoneAppMessage) as Void {
        if (msg.data instanceof Lang.Dictionary) {
            _model.stopDemo();
            _model.receive(msg.data);
        }
    }

    // Le service d'arrière-plan vient d'enregistrer un nouvel état.
    function onStorageChanged() as Void {
        if (!_hasScreen) {
            return;
        }
        if (_model != null) {
            _model.load();
        }
        WatchUi.requestUpdate();
    }
}

// Enregistre l'état envoyé par le téléphone quand l'app est fermée.
(:background)
class PrintBackground extends System.ServiceDelegate {
    function initialize() {
        ServiceDelegate.initialize();
    }

    function onPhoneAppMessage(msg as Communications.PhoneAppMessage) as Void {
        if (msg.data instanceof Lang.Dictionary) {
            Application.Storage.setValue("last", msg.data);
            Application.Storage.setValue("at", Time.now().value());
        }
        Background.exit(null);
    }
}

// Boutons : START actualise, HAUT/BAS change de page, MENU (HAUT maintenu) lance la démo.
class PrintDelegate extends WatchUi.BehaviorDelegate {
    private var _model;

    function initialize(model) {
        BehaviorDelegate.initialize();
        _model = model;
    }

    function onSelect() {
        if (_model.demo) {
            _model.toggleDemo();
        } else {
            _model.requestRefresh();
        }
        return true;
    }

    function onMenu() {
        _model.toggleDemo();
        return true;
    }

    function onNextPage() {
        _model.changePage(1);
        return true;
    }

    function onPreviousPage() {
        _model.changePage(-1);
        return true;
    }
}
