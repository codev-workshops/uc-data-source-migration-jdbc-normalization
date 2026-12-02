package com.workshop.loanservice.support;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

public final class GitInfo {

    private GitInfo() {
    }

    public static String headCommit() {
        return revParse("HEAD");
    }

    public static String revParse(String ref) {
        return run("git", "rev-parse", ref).trim();
    }

    public static boolean isClean(String path) {
        return run("git", "status", "--porcelain", "--", path).isBlank();
    }

    public static byte[] showFile(String ref, String path) {
        return run("git", "show", ref + ":" + path).getBytes(StandardCharsets.UTF_8);
    }

    private static String run(String... command) {
        try {
            Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            if (process.waitFor() != 0) {
                throw new IllegalStateException(String.join(" ", command) + " failed: " + output);
            }
            return output;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
