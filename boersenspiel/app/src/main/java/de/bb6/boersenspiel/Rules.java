package de.bb6.boersenspiel;

/** Die Spielregeln in einfachen Worten. */
final class Rules {
    private Rules() {
    }

    static final String TEXT =
            "Ziel\n"
            + "Wer am Ende das meiste Vermögen hat, gewinnt. Vermögen = Bargeld + alle Aktien zum Schlusskurs.\n\n"
            + "Vorbereitung\n"
            + "Ein Tablet eröffnet das Spiel und legt in der Vorauswahl fest: Startkapital, Anzahl Handkarten, "
            + "welche Kartenarten mitspielen und nach wie vielen ausgespielten Karten das Spiel endet. "
            + "Alle Firmen starten mit dem Kurs 100. Jeder Spieler bekommt zufällig seine Handkarten – "
            + "sie sind nur auf seinem eigenen Tablet zu sehen.\n\n"
            + "Ein Zug\n"
            + "Zu Beginn deines Zuges entscheidest du:\n"
            + "   • Karte ziehen & ausspielen: Du bekommst eine neue Karte (links, mit „NEU“ markiert). "
            + "Ist sie eine Risikokarte, erscheint zuerst ein Hinweis. Wenn alle den letzten Zug angesehen haben, tippst du auf "
            + "„Risikokarte aufdecken“ – dann wird sie für alle ausgeführt und du bekommst eine Ersatzkarte. "
            + "Danach spielst du eine deiner Karten aus – die Kurse ändern sich sofort.\n"
            + "   • Oder verzichten: Du ziehst keine Karte und spielst keine aus, darfst dafür aber Aktien zum aktuellen Kurs "
            + "kaufen und verkaufen, so oft du willst (ggf. bis zur vereinbarten Höchstzahl). Dann tippst du auf „Zug beenden“. "
            + "Aus Versehen verzichtet? Solange du noch nichts gekauft oder verkauft hast, kannst du mit „Doch eine Karte spielen“ zurück.\n\n"
            + "Geheimhaltung (in der Vorauswahl)\n"
            + "• Offen: Alle sehen Geld und Aktien aller Spieler.\n"
            + "• Geheim: Du siehst nur deine eigenen Bestände. Das Protokoll zeigt keine Käufe, Verkäufe oder Zahlungen der anderen.\n"
            + "• Teilweise geheim: Wie geheim, aber bei 25 %, 50 % und 75 % der Karten werden alle Bestände kurz aufgedeckt.\n"
            + "Am Spielende sehen alle alles – auch das vollständige Protokoll.\n\n"
            + "Die Karten\n"
            + "• Kurskarte: Eine bestimmte Firma steigt oder fällt. Gleichzeitig bewegt sich eine andere Firma deiner Wahl "
            + "in die Gegenrichtung – um 20 bis 60 % der Hauptbewegung (steht auf der Karte).\n"
            + "• Wahlkarte: Du wählst, welche Firma steigt oder fällt.\n"
            + "• Verdoppeln / Halbieren: Du wählst die Firma.\n"
            + "• Trendkarte: Eine Firma steigt, alle anderen fallen.\n"
            + "• Risikokarten (rot): Börsenboom, Börsenpanik, Skandal, Sonderdividende, Kapitalerhöhung, Übernahme … "
            + "Sie werden nie von Hand gespielt, sondern sofort beim Ziehen.\n\n"
            + "Grenzen der Kurse\n"
            + "• Steigt ein Kurs über 250, bleibt er bei 250. Jeder Aktionär bekommt den Betrag über 250 pro Aktie ausgezahlt.\n"
            + "• Fällt ein Kurs unter 10, bleibt er bei 10. Jeder Aktionär muss 20 pro Aktie nachzahlen. "
            + "Wer nicht genug Geld hat, gibt die Aktien, die er nicht bezahlen kann, an die Bank zurück. "
            + "Mit der Option „Notverkauf“ darf er stattdessen andere Aktien verkaufen – aber nur so viele, wie zum Bezahlen nötig sind; "
            + "ein Überschuss bleibt sein Guthaben. (Gilt auch bei der Risikokarte „Kapitalerhöhung“.)\n"
            + "• Beim Halbieren wird auf volle Zehner abgerundet (z. B. 150 → 70).\n\n"
            + "Spielende\n"
            + "Sind so viele Karten ausgespielt wie vereinbart (Risikokarten zählen mit), endet das Spiel sofort. "
            + "Das Spiel endet auch, wenn alle Karten aufgebraucht sind. Der Gastgeber kann es im Menü auch vorher beenden.\n\n"
            + "Tipps\n"
            + "• Tippe auf eine Firma auf dem Spielbrett, um zu sehen, wer wie viele Aktien besitzt.\n"
            + "• Tippe einmal auf eine Karte, um sie auszuwählen – ein zweites Tippen spielt sie aus.\n"
            + "• Mehrere Spieler an einem Tablet: Vor jedem Zug erscheint ein Hinweis, das Tablet weiterzugeben.\n"
            + "• Bricht die WLAN-Verbindung ab, einfach auf „Neu verbinden“ tippen – dein Spielstand bleibt erhalten.";
}
