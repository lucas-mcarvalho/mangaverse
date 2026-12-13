package com.mangaverse.integration;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import org.springframework.web.reactive.function.client.ClientRequest;

import com.mangaverse.provider.MockHttp;
import com.mangaverse.provider.MockHttp.Reply;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Suwayomi simulado: responde às operações GraphQL de extensões e fontes guardando o estado em memória
 * (o que está instalado) e registrando cada instalação/desinstalação.
 */
public final class FakeSuwayomi {

    private static final ObjectMapper JSON = JsonMapper.builder().build();

    /** Extensão do repositório e as fontes que ela cria ao ser instalada. */
    public static final class Ext {
        final String pkg;
        final String name;
        final String lang;
        volatile boolean installed;
        boolean obsolete;
        String contentWarning;
        final List<String[]> sources = new ArrayList<>(); // {id, nome, idioma}

        Ext(String pkg, String name, String lang) {
            this.pkg = pkg;
            this.name = name;
            this.lang = lang;
        }

        public Ext source(String id, String name, String lang) {
            sources.add(new String[] {id, name, lang});
            return this;
        }

        public Ext installed() {
            this.installed = true;
            return this;
        }

        public Ext adult() {
            this.contentWarning = "NSFW";
            return this;
        }
    }

    final Map<String, Ext> extensions = new ConcurrentHashMap<>();
    /** "install:pkg" / "uninstall:pkg", na ordem em que chegaram. */
    public final List<String> actions = new CopyOnWriteArrayList<>();
    public final MockHttp http = new MockHttp(this::handle);

    public void reset() {
        extensions.clear();
        actions.clear();
    }

    public Ext add(String pkg, String name, String lang) {
        Ext e = new Ext(pkg, name, lang);
        extensions.put(pkg, e);
        return e;
    }

    public boolean isInstalled(String pkg) {
        Ext e = extensions.get(pkg);
        return e != null && e.installed;
    }

    private Reply handle(ClientRequest req) {
        JsonNode body = JSON.readTree(MockHttp.bodyOf(req));
        String query = body.path("query").asString();
        JsonNode vars = body.path("variables");
        if (query.contains("aboutServer")) {
            return Reply.json("{\"data\":{\"aboutServer\":{\"name\":\"Suwayomi\",\"version\":\"v2.4.2366\",\"buildType\":\"Stable\"}}}");
        }
        if (query.contains("fetchExtensions")) {
            return Reply.json("{\"data\":{\"fetchExtensions\":{\"extensions\":[]}}}");
        }
        if (query.contains("updateExtension")) {
            String pkg = vars.path("id").asString();
            Ext e = extensions.get(pkg);
            if (e == null) {
                return Reply.json("{\"data\":{\"updateExtension\":{\"extension\":null}}}");
            }
            if (vars.path("patch").path("install").asBoolean(false)) {
                actions.add("install:" + pkg);
                e.installed = true;
            } else if (vars.path("patch").path("uninstall").asBoolean(false)) {
                actions.add("uninstall:" + pkg);
                e.installed = false;
            }
            return Reply.json("{\"data\":{\"updateExtension\":{\"extension\":{\"pkgName\":\"" + pkg + "\",\"isInstalled\":"
                    + e.installed + ",\"hasUpdate\":false}}}}");
        }
        if (query.contains("extensions {")) {
            List<Map<String, Object>> nodes = new ArrayList<>();
            for (Ext e : extensions.values()) {
                Map<String, Object> n = new java.util.HashMap<>();
                n.put("pkgName", e.pkg);
                n.put("name", e.name);
                n.put("lang", e.lang);
                n.put("versionName", "1.4.1");
                n.put("iconUrl", null);
                n.put("isInstalled", e.installed);
                n.put("hasUpdate", false);
                n.put("isObsolete", e.obsolete);
                n.put("contentWarning", e.contentWarning);
                n.put("storeIndexUrl", "https://example.test/index.min.json");
                nodes.add(n);
            }
            return Reply.json(JSON.writeValueAsString(Map.of("data", Map.of("extensions", Map.of("nodes", nodes)))));
        }
        if (query.contains("sources {")) {
            List<Map<String, Object>> nodes = new ArrayList<>();
            for (Ext e : extensions.values()) {
                if (!e.installed) {
                    continue;
                }
                for (String[] s : e.sources) {
                    Map<String, Object> n = new java.util.HashMap<>();
                    n.put("id", s[0]);
                    n.put("name", s[1]);
                    n.put("lang", s[2]);
                    n.put("displayName", s[1]);
                    n.put("iconUrl", null);
                    n.put("isConfigurable", false);
                    n.put("supportsLatest", true);
                    n.put("contentWarning", e.contentWarning);
                    n.put("extension", Map.of("pkgName", e.pkg, "name", e.name));
                    nodes.add(n);
                }
            }
            return Reply.json(JSON.writeValueAsString(Map.of("data", Map.of("sources", Map.of("nodes", nodes)))));
        }
        return Reply.json("{\"errors\":[{\"message\":\"Operação não simulada\"}],\"data\":null}");
    }
}
