package com.kestrelbank.core.screen;

import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** BNKMENU: the teller main menu (map BNK1ME), routing an action to its transaction. */
@Component
public class MenuScreen extends ScreenProgram {

    static final Map<String, String> ROUTES = Map.of("1", "ODCS", "2", "ODAC", "3", "OCCS", "4", "OCAC",
            "5", "OUAC", "6", "OCRA", "7", "OTFN", "A", "OCCA");

    @Override
    public String name() {
        return "BNKMENU";
    }

    @Override
    public List<String> links() {
        return List.of();
    }

    @Override
    void converse(Terminal t) {
        BmsMap map = new BmsMap("BNK1ME", "BNK1MAI", "COMPANY", 43, "ACTION", 1, "MESSAGE", 79, "DUMMY", 1);
        if (t.calen == 0) {
            map.clear();
            t.send(map, "ERASE", "FREEKB");
        } else if (t.aid == Terminal.PA1 || t.aid == Terminal.PA2 || t.aid == Terminal.PA3) {
            // CONTINUE
        } else if (t.aid == Terminal.PF3 || t.aid == Terminal.PF12) {
            t.sendText("Session Ended");
            t.end();
        } else if (t.aid == Terminal.CLEAR) {
            t.sendControlErase();
            t.end();
        } else if (t.aid == Terminal.ENTER) {
            if (!t.receive(map)) {
                map.clear();
                t.send(map, "ERASE", "FREEKB");
            }
            String action = map.get("ACTION");
            if (!ROUTES.containsKey(action)) {
                map.set("MESSAGE", "You must enter a valid value (1-7 or A).");
            } else {
                t.returnImmediate(ROUTES.get(action));
            }
            t.send(map, "DATAONLY", "ALARM", "FREEKB");
        } else {
            map.clear();
            map.set("MESSAGE", "Invalid key pressed.");
            t.send(map, "DATAONLY", "ALARM", "FREEKB");
        }
        t.returnTransid("OMEN", " ");
    }
}
