package com.kestrelbank.core.cics;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import org.springframework.stereotype.Component;

/** All {@link CicsProgram} beans by CICS program name (the CSD PROGRAM definitions). */
@Component
public class ProgramRegistry {

    private final Map<String, CicsProgram> programs = new TreeMap<>();

    public ProgramRegistry(List<CicsProgram> discovered) {
        for (CicsProgram p : discovered) {
            CicsProgram previous = programs.put(p.name(), p);
            if (previous != null) {
                throw new IllegalStateException("Program " + p.name() + " is implemented by both "
                        + previous.getClass().getName() + " and " + p.getClass().getName());
            }
        }
    }

    public Optional<CicsProgram> find(String name) {
        return Optional.ofNullable(programs.get(name));
    }

    public SortedSet<String> names() {
        return new TreeSet<>(programs.keySet());
    }
}
