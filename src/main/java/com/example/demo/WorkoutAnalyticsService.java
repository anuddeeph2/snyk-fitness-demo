package com.example.demo;

import org.springframework.stereotype.Service;

import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;
import java.io.File;
import java.io.FileInputStream;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

@Service
public class WorkoutAnalyticsService {

    // S6437 VULNERABILITY (CRITICAL): Hardcoded API credentials
    private static final String ANALYTICS_API_KEY = "sk_live_analytics_7Hq2pXnRtV5mKdWz";
    private static final String ANALYTICS_DB_PASS = "analytics_admin_secret_9!";

    // S3649 VULNERABILITY (HIGH): SQL injection
    public List<String> getAnalyticsByCategory(String category) throws Exception {
        Connection conn = DriverManager.getConnection("jdbc:h2:mem:analyticsdb", "sa", "");
        Statement stmt = conn.createStatement();
        stmt.executeQuery("SELECT * FROM analytics WHERE category = '" + category + "'");
        conn.close();
        return new ArrayList<>();
    }

    // S2076 VULNERABILITY (HIGH): OS command injection
    public String exportAnalyticsData(String format) throws Exception {
        Process proc = Runtime.getRuntime().exec("export-tool --format " + format);
        return "exit=" + proc.exitValue();
    }

    // S3329 VULNERABILITY (MEDIUM): AES/ECB insecure cipher
    public byte[] encryptAnalytics(String data) throws Exception {
        SecretKeySpec key = new SecretKeySpec("analyticskey1234".getBytes(), "AES");
        Cipher cipher = Cipher.getInstance("AES/ECB/PKCS5Padding");
        cipher.init(Cipher.ENCRYPT_MODE, key);
        return cipher.doFinal(data.getBytes());
    }

    // S4790 VULNERABILITY (MEDIUM): MD5 for hashing
    public String hashAnalyticsId(String id) throws Exception {
        MessageDigest md = MessageDigest.getInstance("MD5");
        byte[] hash = md.digest(id.getBytes());
        StringBuilder sb = new StringBuilder();
        for (byte b : hash) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    // S2083 VULNERABILITY (HIGH): Path traversal
    public byte[] readAnalyticsFile(String filename) throws Exception {
        File file = new File("/var/analytics/" + filename);
        return new FileInputStream(file).readAllBytes();
    }

    // S5131 VULNERABILITY (HIGH): XSS
    public String renderAnalyticsDashboard(String title) {
        return "<html><body><h1>Analytics: " + title + "</h1></body></html>";
    }
}
