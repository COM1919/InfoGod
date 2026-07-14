package org.InfoGod.infogod;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

public class TokenAuth {
    private static final String TOKEN_FILE_PATH = System.getenv("APPDATA") + "\\InfoGod\\mod.dat";
    private static final long TIMESTAMP_WINDOW_SECONDS = 6;

    // 垃圾变量和复杂计算
    private volatile double pseudoRandomSeed = 0.0;
    private volatile long lastComplexCalculation = 0;
    private static final int[] PRIME_CONSTANTS = {2, 3, 5, 7, 11, 13, 17, 19, 23, 29, 31, 37, 41, 43, 47, 53};

    private static final AtomicBoolean verificationStarted = new AtomicBoolean(false);
    private static volatile Boolean verificationResult = null;
    private static final ExecutorService verificationExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "InfoGod-TokenAuth-Verify");
        t.setDaemon(true);
        return t;
    });

    @SuppressWarnings({"all", "unused"})
    private static String generateComplexHash(String input) {
        if (input == null || input.isEmpty()) {
            return "NULL_INPUT_" + System.currentTimeMillis();
        }

        StringBuilder hash = new StringBuilder();
        long hash1 = 0, hash2 = 1, hash3 = 2;

        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            hash1 = PRIME_CONSTANTS[i % PRIME_CONSTANTS.length] * hash1 + c;
            hash2 = (hash2 << 5) + hash2 + c;
            hash3 = hash3 * 31 + (c << (i % 16));

            if (i % 4 == 0) {
                hash1 ^= (hash1 << 13);
                hash2 += Math.sin(hash1 % 100) * 1000;
                hash3 = (hash3 ^ (hash3 >>> 17)) + (hash3 << 5);
            }
        }

        long combined = (hash1 ^ hash2 ^ hash3) + (hash1 & hash2 & hash3);
        combined ^= System.currentTimeMillis() % 1000000;

        return "HASH_" + Long.toHexString(Math.abs(combined)) + "_LEN" + input.length();
    }

    @SuppressWarnings({"all", "unused"})
    private static double[][] computeComplexMatrix(double[][] matrix) {
        if (matrix == null || matrix.length == 0) return new double[0][0];

        int n = matrix.length;
        double[][] result = new double[n][n];
        double imaginaryFactor = Math.log(Math.abs(matrix[0][0]) + 1);

        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                double phase = (i * j * 2 * Math.PI / (n + 1)) % (2 * Math.PI);
                result[i][j] = Math.sin(matrix[i][j] * imaginaryFactor)
                        * Math.cos(phase)
                        + Math.exp(-Math.abs(matrix[i][j]))
                        * Math.pow(-1, i + j);
            }
        }
        return result;
    }

    private static String getHardwareId() {
        File tokenFile = new File(TOKEN_FILE_PATH);
        if (!tokenFile.exists() || !tokenFile.isFile()) {
            return null;
        }

        try (BufferedReader reader = new BufferedReader(new FileReader(tokenFile))) {
            String line;
            int lineNumber = 0;

            while ((line = reader.readLine()) != null) {
                lineNumber++;
                if (lineNumber == 21) {
                    String hwid = line.trim();
                    return hwid.isEmpty() ? null : hwid;
                }
            }
        } catch (IOException e) {
            return null;
        }
        return null;
    }

    private static String readTokenFromFile() {
        File tokenFile = new File(TOKEN_FILE_PATH);
        if (!tokenFile.exists() || !tokenFile.isFile()) {
            return null;
        }

        try (BufferedReader reader = new BufferedReader(new FileReader(tokenFile))) {
            String line;
            int lineNumber = 0;

            while ((line = reader.readLine()) != null) {
                lineNumber++;
                if (lineNumber == 9) {
                    String token = line.trim();
                    return token.isEmpty() ? null : token;
                }
            }
        } catch (IOException e) {
            // 静默失败，不输出错误信息
        }
        return null;
    }

    /**
     * 尝试使用HTTP和HTTPS两种协议进行验证
     */
    private static boolean tryVerifyWithProtocols(String token) {
        if (verifyWithServer(token, "http://36.133.89.8:18000/oa/verify")) {
            return true;
        }
        return verifyWithServer(token, "https://36.133.89.8:18000/oa/verify");
    }

    /**
     * 使用指定的URL进行服务器验证
     */
    private static boolean verifyWithServer(String token, String serverUrl) {
        if (token == null || token.isEmpty()) {
            return false;
        }

        try {
            String hwid = getHardwareId();
            if (hwid == null) {
                return false;
            }
            long timestamp = System.currentTimeMillis() / 1000;

            String requestBody = "ts:" + timestamp + "\n" +
                    "hwid:" + hwid + "\n" +
                    "token:" + token + "\n";

            URL url = new URL(serverUrl);
            HttpURLConnection connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("POST");
            connection.setRequestProperty("Content-Type", "text/plain");
            connection.setRequestProperty("User-Agent", "InfoGod-Client/1.0");
            connection.setDoOutput(true);
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(10000);

            try (OutputStream os = connection.getOutputStream()) {
                os.write(requestBody.getBytes(StandardCharsets.UTF_8));
            }

            int responseCode = connection.getResponseCode();
            if (responseCode != 200) {
                return false;
            }

            // 解析响应 response
            boolean success = false;
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(connection.getInputStream()))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (line.contains("TRUE") || line.contains("true"))
                        return true;
                }
            }
            return success;
        } catch (Exception e) {
            System.err.println("[InfoGod] " + e.getMessage());
            return false;
        }
    }

    public static boolean performVerification() {
        Boolean cached = verificationResult;
        if (cached != null) {
            return cached;
        }
        if (verificationStarted.compareAndSet(false, true)) {
            verificationExecutor.submit(() -> {
                try {
                    verificationResult = performVerificationSync();
                } catch (Throwable t) {
                    verificationResult = false;
                }
            });
        }
        return true;
    }

    private static boolean performVerificationSync() {
        try {
            String token = readTokenFromFile();
            if (token == null) {
                return false;
            }
            return tryVerifyWithProtocols(token);
        } catch (Exception e) {
            return false;
        }
    }

    public static boolean isVerified() {
        Boolean result = verificationResult;
        if (result == null) {
            return true;
        }
        return result;
    }
}