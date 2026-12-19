/*
 * Copyright 2026 Lytso.
 * GPL-3.0-or-later — Part of LytsoVault.
 * Lightweight lossless XML DOM + parser + serializer (zero external deps, JVM & Android identical).
 */
package com.lytso.vault.kdbx;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class XmlNode {
    public String name;
    public final LinkedHashMap<String, String> attrs = new LinkedHashMap<String, String>();
    public final List<XmlNode> children = new ArrayList<XmlNode>();
    public String text = "";

    public XmlNode(String name) {
        this.name = name;
    }

    public XmlNode child(String tag) {
        for (XmlNode n : children) if (tag.equals(n.name)) return n;
        return null;
    }

    public List<XmlNode> childrenNamed(String tag) {
        List<XmlNode> out = new ArrayList<XmlNode>();
        for (XmlNode n : children) if (tag.equals(n.name)) out.add(n);
        return out;
    }

    public XmlNode getOrCreateChild(String tag) {
        XmlNode existing = child(tag);
        if (existing != null) return existing;
        XmlNode created = new XmlNode(tag);
        children.add(created);
        return created;
    }

    public String childText(String tag, String def) {
        XmlNode n = child(tag);
        return (n == null || n.text == null) ? def : n.text;
    }

    public void setChildText(String tag, String value) {
        getOrCreateChild(tag).text = value == null ? "" : value;
    }

    public boolean removeChild(XmlNode target) {
        return children.remove(target);
    }

    public void removeChildrenNamed(String tag) {
        for (int i = children.size() - 1; i >= 0; i--) {
            if (tag.equals(children.get(i).name)) children.remove(i);
        }
    }

    public String attr(String key) {
        return attrs.get(key);
    }

    public boolean isProtected() {
        String p = attrs.get("Protected");
        return p != null && p.equalsIgnoreCase("True");
    }

    public XmlNode deepCopy() {
        XmlNode copy = new XmlNode(this.name);
        copy.attrs.putAll(this.attrs);
        copy.text = this.text;
        for (XmlNode c : this.children) copy.children.add(c.deepCopy());
        return copy;
    }

    public static XmlNode parse(String xml) {
        Parser p = new Parser(xml);
        return p.parseDocument();
    }

    public String toXmlDocument() {
        StringBuilder sb = new StringBuilder(4096);
        sb.append("<?xml version=\"1.0\" encoding=\"utf-8\" standalone=\"yes\"?>\n");
        serialize(sb, 0);
        return sb.toString();
    }

    private void serialize(StringBuilder sb, int depth) {
        sb.append('<').append(name);
        for (Map.Entry<String, String> e : attrs.entrySet()) {
            sb.append(' ').append(e.getKey()).append("=\"").append(escapeAttr(e.getValue())).append('"');
        }
        if (children.isEmpty()) {
            if (text == null || text.isEmpty()) {
                sb.append(" />");
            } else {
                sb.append('>').append(escapeText(text)).append("</").append(name).append('>');
            }
            return;
        }
        sb.append('>');
        for (XmlNode c : children) {
            c.serialize(sb, depth + 1);
        }
        sb.append("</").append(name).append('>');
    }

    private static String escapeText(String s) {
        StringBuilder sb = new StringBuilder(s.length() + 16);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '&': sb.append("&amp;"); break;
                case '<': sb.append("&lt;"); break;
                case '>': sb.append("&gt;"); break;
                default: sb.append(c);
            }
        }
        return sb.toString();
    }

    private static String escapeAttr(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length() + 8);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '&': sb.append("&amp;"); break;
                case '<': sb.append("&lt;"); break;
                case '>': sb.append("&gt;"); break;
                case '"': sb.append("&quot;"); break;
                case '\'': sb.append("&apos;"); break;
                default: sb.append(c);
            }
        }
        return sb.toString();
    }

    private static final class Parser {
        private final String s;
        private final int n;
        private int i;

        Parser(String s) {
            // Strip optional UTF-8 BOM
            this.s = (s.length() > 0 && s.charAt(0) == '\uFEFF') ? s.substring(1) : s;
            this.n = this.s.length();
        }

        XmlNode parseDocument() {
            while (i < n) {
                skipWs();
                if (i >= n) break;
                if (startsWith("<?")) {
                    int end = s.indexOf("?>", i + 2);
                    i = end < 0 ? n : end + 2;
                } else if (startsWith("<!--")) {
                    int end = s.indexOf("-->", i + 4);
                    i = end < 0 ? n : end + 3;
                } else if (startsWith("<!DOCTYPE")) {
                    int end = s.indexOf('>', i + 9);
                    i = end < 0 ? n : end + 1;
                } else if (s.charAt(i) == '<') {
                    return parseElement();
                } else {
                    i++;
                }
            }
            throw new IllegalArgumentException("Empty XML document");
        }

        private XmlNode parseElement() {
            expect('<');
            String tag = readName();
            XmlNode node = new XmlNode(tag);
            while (i < n) {
                skipWs();
                if (i >= n) break;
                char c = s.charAt(i);
                if (c == '/' && i + 1 < n && s.charAt(i + 1) == '>') {
                    i += 2;
                    return node;
                }
                if (c == '>') {
                    i++;
                    break;
                }
                String attrName = readName();
                skipWs();
                expect('=');
                skipWs();
                String attrVal = readAttrValue();
                node.attrs.put(attrName, attrVal);
            }

            StringBuilder textBuf = new StringBuilder();
            boolean hasChildElement = false;
            while (i < n) {
                if (s.charAt(i) == '<') {
                    if (startsWith("</")) {
                        i += 2;
                        readName();
                        skipWs();
                        expect('>');
                        break;
                    } else if (startsWith("<!--")) {
                        int end = s.indexOf("-->", i + 4);
                        i = end < 0 ? n : end + 3;
                    } else if (startsWith("<![CDATA[")) {
                        int end = s.indexOf("]]>", i + 9);
                        if (end < 0) {
                            textBuf.append(s.substring(i + 9));
                            i = n;
                        } else {
                            textBuf.append(s, i + 9, end);
                            i = end + 3;
                        }
                    } else {
                        hasChildElement = true;
                        node.children.add(parseElement());
                    }
                } else if (s.charAt(i) == '&') {
                    textBuf.append(readEntity());
                } else {
                    textBuf.append(s.charAt(i++));
                }
            }
            if (!hasChildElement) {
                node.text = textBuf.toString();
            }
            return node;
        }

        private String readName() {
            int start = i;
            while (i < n) {
                char c = s.charAt(i);
                if (c <= ' ' || c == '=' || c == '/' || c == '>') break;
                i++;
            }
            if (i == start) throw new IllegalArgumentException("Expected XML name at " + i);
            return s.substring(start, i);
        }

        private String readAttrValue() {
            char quote = s.charAt(i++);
            StringBuilder sb = new StringBuilder();
            while (i < n) {
                char c = s.charAt(i);
                if (c == quote) {
                    i++;
                    return sb.toString();
                }
                if (c == '&') sb.append(readEntity());
                else {
                    sb.append(c);
                    i++;
                }
            }
            return sb.toString();
        }

        private String readEntity() {
            int semi = s.indexOf(';', i + 1);
            if (semi < 0) {
                i++;
                return "&";
            }
            String ent = s.substring(i + 1, semi);
            i = semi + 1;
            if ("lt".equals(ent)) return "<";
            if ("gt".equals(ent)) return ">";
            if ("amp".equals(ent)) return "&";
            if ("quot".equals(ent)) return "\"";
            if ("apos".equals(ent)) return "'";
            if (ent.startsWith("#x") || ent.startsWith("#X")) {
                try {
                    return new String(Character.toChars(Integer.parseInt(ent.substring(2), 16)));
                } catch (Throwable ignored) {
                    return "&" + ent + ";";
                }
            }
            if (ent.startsWith("#")) {
                try {
                    return new String(Character.toChars(Integer.parseInt(ent.substring(1), 10)));
                } catch (Throwable ignored) {
                    return "&" + ent + ";";
                }
            }
            return "&" + ent + ";";
        }

        private void skipWs() {
            while (i < n && s.charAt(i) <= ' ') i++;
        }

        private void expect(char c) {
            if (i >= n || s.charAt(i) != c) {
                throw new IllegalArgumentException("Expected '" + c + "' at " + i);
            }
            i++;
        }

        private boolean startsWith(String prefix) {
            return s.startsWith(prefix, i);
        }
    }
}
