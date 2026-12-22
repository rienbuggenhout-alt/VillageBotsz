package com.villagebots.sim;

import java.util.Collection;
import java.util.Random;

public final class Names {
    public static final String[] ALL = {"Mila", "Finn", "Lotte", "Oscar", "Nora", "Jules", "Emma", "Victor", "Lena", "Arthur", "Noor",
            "Milo", "Ella", "Lars", "Fien", "Robin", "Marie", "Kobe", "Zoe", "Stan", "Lucie", "Wout", "Hanne", "Gus", "Elise",
            "Remy", "Anouk", "Bas", "Olivia", "Seppe", "Juna", "Tuur", "Nina", "Otis", "Camille", "Felix", "Roos", "Hugo",
            "Amber", "Leon", "Ines", "Mats", "Alma", "Cas", "Freya", "Theo", "Iris", "Bram", "Maya", "Sander", "Ada", "Boris",
            "Clara", "Dries", "Esther", "Floris", "Greta", "Henri", "Ida", "Joris", "Karel", "Lise", "Morris", "Nel", "Oona",
            "Pim", "Quinten", "Rosa", "Senne", "Tess", "Ulla", "Vera", "Warre", "Xander", "Yara", "Ziggy"};

    private Names() {}

    public static String fresh(Random rand, Collection<Person> taken) {
        String name = ALL[rand.nextInt(ALL.length)];
        for (int i = 0; i < 30; i++) {
            final String n = name;
            if (taken.stream().noneMatch(p -> p.name.equals(n))) return n;
            name = ALL[rand.nextInt(ALL.length)];
        }
        return name;
    }
}
