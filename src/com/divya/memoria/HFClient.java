package com.divya.memoria;

import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;

public class HFClient {

    private static final String HOST = "https://huggingface.co";

    private static HttpURLConnection open(String url, String token, String method) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestMethod(method);
        c.setConnectTimeout(20000);
        c.setReadTimeout(60000);
        c.setRequestProperty("Authorization", "Bearer " + token);
        c.setRequestProperty("User-Agent", "Memoria/1.0");
        return c;
    }

    private static String readAll(InputStream in) throws Exception {
        if (in == null) return "";
        BufferedReader r = new BufferedReader(new InputStreamReader(in, "UTF-8"));
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = r.readLine()) != null) sb.append(line).append('\n');
        r.close();
        return sb.toString();
    }

    private static String error(HttpURLConnection c) {
        try {
            String body = readAll(c.getErrorStream());
            if (body.length() > 200) body = body.substring(0, 200);
            return "HTTP " + c.getResponseCode() + (body.length() > 0 ? ": " + body.trim() : "");
        } catch (Throwable t) {
            return "network error";
        }
    }

    public static String whoami(String token) throws Exception {
        HttpURLConnection c = open(HOST + "/api/whoami-v2", token, "GET");
        if (c.getResponseCode() != 200) throw new Exception(error(c));
        JSONObject o = new JSONObject(readAll(c.getInputStream()));
        return o.optString("name", "");
    }

    public static String repoId(String token, String repo) throws Exception {
        if (repo.contains("/")) return repo;
        String user = whoami(token);
        if (user.length() == 0) throw new Exception("token not recognised");
        return user + "/" + repo;
    }

    public static void ensureRepo(String token, String id) throws Exception {
        HttpURLConnection c = open(HOST + "/api/repos/create", token, "POST");
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", "application/json");
        JSONObject body = new JSONObject();
        body.put("type", "dataset");
        body.put("name", id.substring(id.indexOf('/') + 1));
        body.put("private", true);
        OutputStream o = c.getOutputStream();
        o.write(body.toString().getBytes("UTF-8"));
        o.close();
        int code = c.getResponseCode();
        if (code == 200 || code == 201 || code == 409) return;
        String msg = error(c);
        if (msg.contains("409") || msg.contains("already")) return;
        throw new Exception(msg);
    }

    public static void upload(String token, String id, String path, byte[] data, String mime) throws Exception {
        if (data.length > 8L * 1024 * 1024) {
            uploadLarge(token, id, path, data);
            return;
        }
        commitBase64(token, id, path, data);
    }

    private static String sha256(byte[] data) throws Exception {
        java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
        byte[] d = md.digest(data);
        StringBuilder sb = new StringBuilder();
        for (byte b : d) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    private static void uploadLarge(String token, String id, String path, byte[] data) throws Exception {
        HttpURLConnection pre = open(HOST + "/api/datasets/" + id + "/preupload/main", token, "POST");
        pre.setDoOutput(true);
        pre.setRequestProperty("Content-Type", "application/json");
        JSONObject file = new JSONObject();
        file.put("path", path);
        file.put("size", data.length);
        int sampleLen = Math.min(512, data.length);
        byte[] sample = new byte[sampleLen];
        System.arraycopy(data, 0, sample, 0, sampleLen);
        file.put("sample", Base64.encodeToString(sample, Base64.NO_WRAP));
        JSONObject body = new JSONObject();
        body.put("files", new JSONArray().put(file));
        OutputStream o = pre.getOutputStream();
        o.write(body.toString().getBytes("UTF-8"));
        o.close();
        if (pre.getResponseCode() != 200) throw new Exception(error(pre));
        JSONArray arr = new JSONObject(readAll(pre.getInputStream())).getJSONArray("files");
        if (arr.length() == 0) throw new Exception("no upload plan");
        JSONObject plan = arr.getJSONObject(0);
        String mode = plan.optString("uploadMode");
        if ("regular".equals(mode)) {
            commitBase64(token, id, path, data);
            return;
        }
        String oid = plan.optString("oid");
        String action = plan.optString("uploadAction");
        if (action.length() == 0) throw new Exception("no upload action");
        if (oid.length() == 0) oid = sha256(data);
        if (!action.startsWith("http")) action = HOST + action;
        String boundary = "----Memoria" + System.currentTimeMillis();
        HttpURLConnection up = (HttpURLConnection) new URL(action).openConnection();
        up.setRequestMethod("POST");
        up.setConnectTimeout(20000);
        up.setReadTimeout(180000);
        up.setRequestProperty("Authorization", "Bearer " + token);
        up.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
        up.setDoOutput(true);
        up.setFixedLengthStreamingMode(-1);
        OutputStream out = up.getOutputStream();
        StringBuilder head = new StringBuilder();
        head.append("--").append(boundary).append("\r\n");
        head.append("Content-Disposition: form-data; name=\"file\"; filename=\"")
                .append(path.substring(path.lastIndexOf('/') + 1)).append("\"\r\n");
        head.append("Content-Type: application/octet-stream\r\n\r\n");
        out.write(head.toString().getBytes("UTF-8"));
        out.write(data);
        out.write(("\r\n--" + boundary + "--\r\n").getBytes("UTF-8"));
        out.close();
        int code = up.getResponseCode();
        if (code != 200 && code != 201 && code != 204) throw new Exception(error(up));
        commitLfs(token, id, path, oid, data.length);
    }

    private static void commitLfs(String token, String id, String path, String oid, long size) throws Exception {
        HttpURLConnection c = open(HOST + "/api/datasets/" + id + "/commit/main", token, "POST");
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", "application/x-ndjson");
        JSONObject headerValue = new JSONObject();
        headerValue.put("key", "header");
        JSONObject h = new JSONObject();
        h.put("summary", "Memoria backup: " + path);
        headerValue.put("value", h);
        JSONObject lfs = new JSONObject();
        lfs.put("path", path);
        lfs.put("oid", oid);
        lfs.put("algo", "sha256");
        lfs.put("size", size);
        JSONObject entry = new JSONObject();
        entry.put("key", "lfsFile");
        entry.put("value", lfs);
        String body = headerValue.toString() + "\n" + entry.toString() + "\n";
        OutputStream o = c.getOutputStream();
        o.write(body.getBytes("UTF-8"));
        o.close();
        int code = c.getResponseCode();
        if (code != 200 && code != 201) throw new Exception(error(c));
    }

    private static void commitBase64(String token, String id, String path, byte[] data) throws Exception {
        String url = HOST + "/api/datasets/" + id + "/commit/main";
        HttpURLConnection c = open(url, token, "POST");
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", "application/x-ndjson");
        JSONObject header = new JSONObject();
        header.put("summary", "Memoria backup: " + path);
        JSONObject headerValue = new JSONObject();
        headerValue.put("key", "header");
        headerValue.put("value", header);
        JSONObject fileValue = new JSONObject();
        fileValue.put("path", path);
        fileValue.put("encoding", "base64");
        fileValue.put("content", Base64.encodeToString(data, Base64.NO_WRAP));
        JSONObject file = new JSONObject();
        file.put("key", "file");
        file.put("value", fileValue);
        String body = headerValue.toString() + "\n" + file.toString() + "\n";
        OutputStream o = c.getOutputStream();
        o.write(body.getBytes("UTF-8"));
        o.close();
        int code = c.getResponseCode();
        if (code != 200 && code != 201) throw new Exception(error(c));
    }

    public static List<String> list(String token, String repo, String folder) throws Exception {
        String id = repoId(token, repo);
        String url = HOST + "/api/datasets/" + id + "/tree/main" + (folder.length() > 0 ? "/" + folder : "");
        HttpURLConnection c = open(url, token, "GET");
        List<String> out = new ArrayList<String>();
        if (c.getResponseCode() == 404) return out;
        if (c.getResponseCode() != 200) throw new Exception(error(c));
        JSONArray arr = new JSONArray(readAll(c.getInputStream()));
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.getJSONObject(i);
            if ("file".equals(o.optString("type"))) out.add(o.optString("path"));
        }
        return out;
    }

    public static List<String> listDirs(String token, String repo, String folder) throws Exception {
        String id = repoId(token, repo);
        String url = HOST + "/api/datasets/" + id + "/tree/main" + (folder.length() > 0 ? "/" + folder : "");
        HttpURLConnection c = open(url, token, "GET");
        List<String> out = new ArrayList<String>();
        if (c.getResponseCode() == 404) return out;
        if (c.getResponseCode() != 200) throw new Exception(error(c));
        JSONArray arr = new JSONArray(readAll(c.getInputStream()));
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.getJSONObject(i);
            if ("directory".equals(o.optString("type"))) out.add(o.optString("path"));
        }
        return out;
    }

    public static byte[] download(String token, String repo, String path) throws Exception {
        String id = repoId(token, repo);
        String url = HOST + "/datasets/" + id + "/resolve/main/" + encodePath(path);
        HttpURLConnection c = open(url, token, "GET");
        if (c.getResponseCode() != 200) throw new Exception(error(c));
        InputStream in = c.getInputStream();
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
        in.close();
        return bo.toByteArray();
    }

    /**
     * Streams a file straight to disk. A whole video in a byte[] is hundreds of megabytes on a phone
     * with a 512 MB heap, which is the same mistake the video editor had.
     */
    public static void downloadTo(String token, String repo, String path, java.io.File out) throws Exception {
        String id = repoId(token, repo);
        String url = HOST + "/datasets/" + id + "/resolve/main/" + encodePath(path);
        HttpURLConnection c = open(url, token, "GET");
        if (c.getResponseCode() != 200) throw new Exception(error(c));
        InputStream in = c.getInputStream();
        java.io.FileOutputStream fo = new java.io.FileOutputStream(out);
        try {
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) fo.write(buf, 0, n);
        } catch (Throwable t) {
            try { fo.close(); } catch (Throwable ignored) { }
            out.delete();
            throw new Exception("Download interrupted");
        } finally {
            try { in.close(); } catch (Throwable ignored) { }
        }
        fo.close();
    }

    private static String encodePath(String path) throws Exception {
        StringBuilder sb = new StringBuilder();
        for (String part : path.split("/")) {
            if (sb.length() > 0) sb.append('/');
            sb.append(URLEncoder.encode(part, "UTF-8").replace("+", "%20"));
        }
        return sb.toString();
    }
}
