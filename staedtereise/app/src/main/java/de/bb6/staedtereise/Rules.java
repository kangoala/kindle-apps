package de.bb6.staedtereise;

/** Spielregeln zum Nachlesen in der App. */
final class Rules {
    private Rules() {
    }

    static final String TEXT =
            "Ziel des Spiels\n"
                    + "Jeder bekommt eine Heimatstadt (kleines Haus in der eigenen Farbe) und mehrere Zielkarten mit Städten "
                    + "aus ganz Deutschland. Wer zuerst alle seine Zielstädte besucht hat und wieder zu Hause ist, gewinnt.\n\n"
                    + "Die Karte\n"
                    + "• Die Städte sind nach Gebieten eingefärbt: Nord (blau), Nordost (rot), West (grün), Mitte (gelb), "
                    + "Südwest (lila) und Süd (orange). Die Zielkarten haben die Farbe ihres Gebiets.\n"
                    + "• Zwischen den Städten liegen kleine weiße Felder. Jede Stadt und jedes weiße Feld zählt als ein Schritt.\n"
                    + "• Deine offenen Ziele sind auf der Karte gelb umrandet, besuchte Ziele bekommen einen grünen Haken.\n"
                    + "• Mit zwei Fingern kannst du die Karte größer und kleiner machen, mit einem Finger verschieben. "
                    + "Doppelt tippen vergrößert ebenfalls. Tippst du eine Stadt an, steht ihr Name unten.\n\n"
                    + "Ein Zug\n"
                    + "1. Würfeln.\n"
                    + "2. Die Felder, die du erreichen kannst, blinken grün. Tippe eines an – deine Figur fährt dorthin.\n"
                    + "• Du musst die ganze Augenzahl gehen und darfst unterwegs nicht umkehren.\n"
                    + "• Ausnahme: In einer deiner offenen Zielstädte darfst du vorher anhalten (der Rest verfällt). "
                    + "Das gilt am Schluss auch für deine Heimatstadt.\n"
                    + "• Ein Ziel zählt nur, wenn dein Zug dort endet. Durchfahren zählt nicht.\n"
                    + "• Mehrere Figuren dürfen auf demselben Feld stehen.\n\n"
                    + "Flughäfen (wenn eingeschaltet)\n"
                    + "Städte mit ✈ haben einen Flughafen. Stehst du zu Beginn deines Zuges auf einem Flughafen, darfst du statt "
                    + "zu würfeln zu einem beliebigen anderen Flughafen fliegen. Danach ist dein Zug vorbei.\n\n"
                    + "Quizfragen an den Zielstädten (wenn eingeschaltet)\n"
                    + "Endet dein Zug in einer deiner Zielstädte, bekommst du eine Frage zu dieser Stadt oder ihrer Umgebung "
                    + "mit vier Antworten (zu jeder Stadt gibt es zehn Fragen, eine wird zufällig gezogen). "
                    + "Richtig: Du spielst ganz normal weiter. Falsch: Du musst eine Runde aussetzen. "
                    + "Das Ziel zählt in beiden Fällen als besucht. Auch Computer-Mitspieler beantworten die Fragen – "
                    + "sie liegen aber nicht immer richtig.\n\n"
                    + "Weitere Einstellungen\n"
                    + "• Bei 6 nochmal: Nach einer 6 darfst du noch einmal würfeln.\n"
                    + "• Zielkarten verdeckt: Die anderen sehen nur, wie viele Ziele du schon geschafft hast. "
                    + "Spielen mehrere an einem Tablet, tippt der Spieler am Zug auf „Meine Ziele zeigen“.\n"
                    + "• Spielende: Entweder sofort, wenn der Erste zu Hause ist, oder es wird weitergespielt, bis alle Plätze vergeben sind.\n\n"
                    + "Computer-Mitspieler\n"
                    + "Bei der Vorauswahl auf „👤 Mensch“ tippen (oder „+ 🤖 Computer“), dann spielt der Computer diesen Platz: "
                    + "„gemütlich“ fährt einfach zum nächsten Ziel und macht auch mal Umwege, „schlau“ plant die kürzeste Rundreise "
                    + "und nutzt Flughäfen geschickt. Seine Zielkarten bleiben verdeckt. Im WLAN-Spiel fügt das Gastgeber-Tablet "
                    + "Computer in der Warteliste hinzu.\n\n"
                    + "Mehrere Tablets (WLAN)\n"
                    + "Alle Tablets müssen im selben WLAN sein. Einer tippt „Neues Spiel“ und dann „Über WLAN mit mehreren Tablets“. "
                    + "Die anderen tippen „Einem Spiel beitreten“ und wählen das Spiel aus der Liste (oder tippen die angezeigte Adresse ein). "
                    + "Jeder sieht die ganze Karte, aber nur die eigenen Zielkarten.\n"
                    + "Beides lässt sich mischen: Am Gastgeber-Tablet und an jedem beitretenden Tablet können auch mehrere Spieler "
                    + "eingetragen werden (höchstens 6 insgesamt).";
}
