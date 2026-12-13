package de.bb6.europafracht;

/** Spielregeln zum Nachlesen in der App. */
public final class Rules {
    private Rules() {
    }

    public static final String TEXT =
            "🚚 Worum geht es?\n"
                    + "Jeder Spieler hat eine kleine Spedition mit einem Lkw. Ihr fahrt quer durch Europa, holt Fracht ab und liefert sie aus. "
                    + "Für jede Lieferung gibt es Geld. Wer am Ende am meisten Geld hat, gewinnt.\n\n"
                    + "🗺 Die Karte\n"
                    + "Zwischen den Städten liegen Straßen, die in Felder eingeteilt sind. Blau gestrichelt sind Fähren bzw. der Tunnel – "
                    + "die kosten einmal pro Fahrt eine Gebühr. Orange Felder sind Ereignisfelder.\n\n"
                    + "📋 Aufträge\n"
                    + "Jeder beginnt in einer zufälligen Heimatstadt mit einem ersten Auftrag. Ein Auftrag sagt: welche Ware, von wo nach wo, und wie viel er bringt. "
                    + "Weitere Aufträge nimmst du aus der Frachtbörse – die sehen alle. Du darfst nur eine bestimmte Zahl Aufträge gleichzeitig haben "
                    + "(Einstellung, meist 3). Wer einen Auftrag zurückgibt, zahlt 20 % des Lohns Vertragsstrafe. "
                    + "Nach jeder Runde verschwindet der älteste Auftrag aus der Börse und ein neuer kommt dazu.\n\n"
                    + "🎲 Ein Zug\n"
                    + "1. Wer möchte, nimmt zuerst Aufträge aus der Frachtbörse an.\n"
                    + "2. Würfeln: Du fährst bis zu so viele Felder, wie der Würfel zeigt (du darfst auch früher anhalten oder stehen bleiben). "
                    + "Tippe dazu das Ziel auf der Karte an oder nimm einen der Knöpfe rechts.\n"
                    + "3. Jedes gefahrene Feld kostet Sprit (Einstellung, meist 20 € pro Feld).\n"
                    + "4. Danach darfst du noch Aufträge annehmen und beendest deinen Zug.\n\n"
                    + "📦 Laden und Abliefern\n"
                    + "Das passiert automatisch, wenn dein Lkw in einer Stadt anhält: Erst wird abgeliefert (du bekommst das Geld), dann wird eingeladen, "
                    + "was du dort abholen sollst. Auf den Lkw passen nur so viele Ladungen, wie eingestellt (meist 2). "
                    + "Nimmst du einen Auftrag an, während du schon in der Abholstadt stehst, wird sofort eingeladen. "
                    + "Durchfahren reicht nicht – du musst in der Stadt anhalten.\n\n"
                    + "🃏 Ereignisfelder\n"
                    + "Endet deine Fahrt auf einem orangen Feld, ziehst du eine Ereigniskarte: Stau, Reifenpanne, Bonus vom Kunden, "
                    + "noch einmal würfeln, ein zusätzlicher Auftrag und anderes.\n\n"
                    + "🔒 Geheime Aufträge\n"
                    + "Wenn eingestellt, sieht jeder nur seine eigenen Aufträge. Mit mehreren Tablets im WLAN sieht jeder seine Aufträge auf seinem eigenen Tablet. "
                    + "Spielen mehrere an einem Tablet, wird es vor jedem Zug abgedeckt und weitergegeben.\n\n"
                    + "🏁 Spielende\n"
                    + "Nach der eingestellten Zahl an Runden – oder, wenn eingestellt, sobald jemand das Geldziel erreicht hat. "
                    + "Die angefangene Runde wird noch zu Ende gespielt, damit alle gleich oft dran waren. "
                    + "Es zählt nur das Geld; nicht erledigte Aufträge bringen nichts, kosten aber auch nichts. Geld darf ins Minus gehen.\n\n"
                    + "🤖 Computer-Mitspieler\n"
                    + "In der Vorauswahl kannst du bis zu 5 Computer-Lkws dazunehmen. „Gemütlich“ fährt eher planlos zum nächsten Ziel und bummelt auch mal. "
                    + "„Schlau“ rechnet, welche Aufträge sich lohnen, und gibt Aufträge zurück, die bis Spielende nicht mehr zu schaffen sind. "
                    + "Die Computer laufen auf dem Tablet, das das Spiel eröffnet – sie spielen also auch im WLAN-Spiel mit.\n\n"
                    + "📶 Mehrere Tablets\n"
                    + "Alle Tablets ins selbe WLAN. Ein Tablet eröffnet das Spiel, die anderen tippen „Einem Spiel beitreten“. "
                    + "Das Spiel wird in der Liste gefunden oder ihr tippt die angezeigte Adresse ein. "
                    + "Mehrere Spieler an einem Tablet und Spieler mit eigenem Tablet können gemischt mitspielen.";
}
