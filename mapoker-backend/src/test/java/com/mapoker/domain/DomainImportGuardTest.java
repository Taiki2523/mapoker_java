package com.mapoker.domain;

import com.sun.source.tree.ImportTree;
import com.sun.source.util.JavacTask;
import org.junit.jupiter.api.Test;

import javax.tools.ToolProvider;
import java.lang.module.ModuleFinder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

class DomainImportGuardTest {

    @Test
    void domainImportsOnlyDomainTypesJavaStandardLibraryAndJacksonAnnotations() throws Exception {
        Path domain = Path.of("src/main/java/com/mapoker/domain");
        if (Files.notExists(domain)) {
            domain = Path.of("mapoker-backend").resolve(domain);
        }

        var standardPackages = ModuleFinder.ofSystem().findAll().stream()
                .map(module -> module.descriptor())
                .filter(module -> module.name().startsWith("java."))
                .flatMap(module -> module.exports().stream())
                .filter(export -> !export.isQualified())
                .map(export -> export.source())
                .collect(Collectors.toUnmodifiableSet());

        try (var files = Files.walk(domain)) {
            var sources = files.filter(path -> path.toString().endsWith(".java")).sorted().toList();
            assertThat(sources).isNotEmpty();

            var compiler = ToolProvider.getSystemJavaCompiler();
            try (var fileManager = compiler.getStandardFileManager(null, null, null)) {
                var task = (JavacTask) compiler.getTask(null, fileManager, null, List.of("-proc:none"), null,
                        fileManager.getJavaFileObjectsFromPaths(sources));
                var violations = new ArrayList<String>();
                for (var source : task.parse()) {
                    for (ImportTree imported : source.getImports()) {
                        String name = imported.getQualifiedIdentifier().toString();
                        if (!name.startsWith("com.mapoker.domain.")
                                && !name.startsWith("com.fasterxml.jackson.annotation.")
                                && !isStandardImport(name, standardPackages)) {
                            violations.add(source.getSourceFile().getName() + ": " + imported.toString().strip());
                        }
                    }
                }
                assertThat(violations).as("framework imports in domain sources").isEmpty();
            }
        }
    }

    private static boolean isStandardImport(String name, Set<String> standardPackages) {
        if (name.endsWith(".*") && standardPackages.contains(name.substring(0, name.length() - 2))) {
            return true;
        }
        // Strip nested types or static members until the enclosing top-level type is found.
        for (String candidate = name; candidate.contains("."); candidate = candidate.substring(0, candidate.lastIndexOf('.'))) {
            int separator = candidate.lastIndexOf('.');
            if (standardPackages.contains(candidate.substring(0, separator))) {
                try {
                    var type = Class.forName(candidate, false, ClassLoader.getPlatformClassLoader());
                    return type.getModule().getName().startsWith("java.");
                } catch (ClassNotFoundException ignored) {
                    return false;
                }
            }
        }
        return false;
    }
}
