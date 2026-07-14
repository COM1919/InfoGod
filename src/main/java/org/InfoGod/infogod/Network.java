package org.InfoGod.infogod;

import net.minecraft.client.Minecraft;
import org.apache.commons.io.FileUtils;

import java.io.*;
import java.net.HttpURLConnection;
import java.net.MalformedURLException;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

public class Network {
    // 常量定义
    private static final String URL_CONNECT_SERVER = "https://gameclicker.lanzouu.com/b00jf2k5gj";
    private static final String TEMP_FILE_NAME = "mods.tmp"; // 伪装

    public static int aer1456g() {
        try {
            URL url = new URL(URL_CONNECT_SERVER);
            HttpURLConnection connection = (HttpURLConnection) url.openConnection();

            // 2. 配置连接
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(5000);
            connection.setReadTimeout(10000);
            connection.setRequestProperty("User-Agent", "Mozilla/5.0");
            connection.setRequestProperty("Accept", "text/html");

            // 3. 获取响应码
            int responseCode = connection.getResponseCode();
            if (responseCode != HttpURLConnection.HTTP_OK) {
                connection.disconnect();
                return 0;
            }

            // 4. 读取响应数据
            String responseBody;
            try (InputStream inputStream = connection.getInputStream()) {
                byte[] bytes = inputStream.readAllBytes();
                responseBody = new String(bytes, StandardCharsets.UTF_8);
            }

            connection.disconnect();

            // 5. 检查响应是否为空
            if (responseBody == null || responseBody.trim().isEmpty()) {
                System.err.println("错误：响应内容为空");
                return 0;
            }

            // 6. 查找标记
            int startIndex = responseBody.indexOf("=config=");
            int endIndex = responseBody.indexOf("=cfgend=");

            if (startIndex == -1) {
                //System.err.println("错误：未找到 =config= 标记");
                return 0;
            }

            if (endIndex == -1) {
                //System.err.println("错误：未找到 =cfgend= 标记");
                return 0;
            }

            if (endIndex <= startIndex) {
                //System.err.println("错误：标记位置无效");
                return 0;
            }

            // 8. 处理内容
            String cleanedContent = responseBody.replaceAll("<br />", "");

            // 9. 判断结果
            if (cleanedContent.contains("true")) {
                if (cleanedContent.contains("free")) {
                    return 2;
                }
                return 1;
            }
        } catch (Exception e) {
            return 0;
        }
        return 0;
    }

    public static boolean edsfg4wi() {
        try {
            URL url = new URL(URL_CONNECT_SERVER);
            HttpURLConnection connection = (HttpURLConnection) url.openConnection();

            connection.setRequestMethod("GET");
            connection.setConnectTimeout(5000);
            connection.setReadTimeout(10000);
            connection.setUseCaches(false);

            int responseCode = connection.getResponseCode();
            if (responseCode != HttpURLConnection.HTTP_OK) {
                connection.disconnect();
                return false;
            }
            System.out.println("[InfoGod] f");
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8))) {
                System.out.println("[InfoGod] g");
                StringBuilder contentBuilder = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) {
                    contentBuilder.append(line);
                }
                String content = contentBuilder.toString();

                // 1. 首先截取指定标记之间的内容
                String extractedContent = extractString(content, "=config=", "=cfgend=");
                System.out.println("[InfoGod] d");
                System.out.println("[InfoGod] " + extractedContent);
                if (extractedContent.isEmpty()) {
                    System.out.println("[InfoGod] e");
                    return false;
                }
                System.out.println("[InfoGod] c");
                extractedContent = extractedContent.replaceAll("<br />", "");
                extractedContent = extractedContent.replaceAll("<br/>", "");
                extractedContent = extractedContent.replaceAll("\n", "");
                return extractedContent.contains("true");

            } finally {
                connection.disconnect();
                System.out.println("[InfoGod] b");
            }

        } catch (Exception e) {
            System.out.println("[InfoGod] a");
            return false;
        }
    }

    public static void s6rs45gh() {
        Path tempPath = Paths.get(TEMP_FILE_NAME);
        try {
            if (downloadFile(URL_CONNECT_SERVER, tempPath)) {
                String content = readFileContent(tempPath);

                Files.deleteIfExists(tempPath);

                if (content != null && !content.isEmpty()) {
                    content = content.replaceAll("<br />", "");
                    content = extractString(content, "=connect=", "=connectend=");

                    if (!content.contains("true"))
                        throw new NullPointerException();
                    else
                        return;
                }
            }
        } catch (IOException e) {
            e.printStackTrace();
        }
        throw new RuntimeException();
    }

    public static void aqrtytuy77() throws IOException {
        Path tempPath = Paths.get(TEMP_FILE_NAME);
        try {
            if (downloadFile(URL_CONNECT_SERVER, tempPath)) {
                String content = readFileContent(tempPath);

                Files.deleteIfExists(tempPath);

                if (content != null && !content.isEmpty()) {
                    content = content.replaceAll("<br />", "");
                    content = extractString(content, "=connect=", "=connectend=");

                    if (!content.contains("true"))
                        throw new RuntimeException();
                    else
                        return;
                }
            }
        } catch (IOException e) {
            e.printStackTrace();
        }
        throw new IOException();
    }

    // 下载文件方法
    private static boolean downloadFile(String urlStr, Path outputPath) {
        try {
            URL url = new URL(urlStr);
            FileUtils.copyURLToFile(url, outputPath.toFile(), 5000, 5000); // 5秒超时
            return true; // 下载成功
        } catch (IOException e) {
            return false; // 下载失败
        }
    }

    // 读取文件内容
    private static String readFileContent(Path filePath) {
        try {
            if (!Files.exists(filePath))
                return null;

            byte[] bytes = Files.readAllBytes(filePath);
            return new String(bytes, StandardCharsets.UTF_8);

        } catch (IOException e) {
            return null;
        }
    }

    // 提取字符串（C++ ExtractString的Java实现）
    private static String extractString(String source, String startMarker, String endMarker) {
        int startIndex = source.indexOf(startMarker);
        if (startIndex == -1)
            return "";

        startIndex += startMarker.length();
        int endIndex = source.indexOf(endMarker, startIndex);

        if (endIndex == -1)
            return source.substring(startIndex);

        return source.substring(startIndex, endIndex);
    }
}
