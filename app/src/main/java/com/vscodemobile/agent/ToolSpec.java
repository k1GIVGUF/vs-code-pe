package com.vscodemobile.agent;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * 工具描述：名称、说明、JSON Schema 参数、风险等级与是否只读。
 * 对应 Operit 的 AITool / ToolRegistration 中的工具元数据。
 */
public final class ToolSpec {
    public static final int RISK_SAFE = 0;      // 只读、无副作用
    public static final int RISK_ASK = 1;       // 默认询问
    public static final int RISK_DANGER = 2;    // 高危，弹窗必须展示完整命令/路径/diff

    public final String name;
    public final String description;
    public final String category;
    public final int risk;
    public final boolean readOnly;
    public final JSONObject parameters;
    public boolean enabled = true;

    private ToolSpec(Builder b) {
        this.name = b.name;
        this.description = b.description;
        this.category = b.category;
        this.risk = b.risk;
        this.readOnly = b.readOnly;
        this.parameters = b.schema;
    }

    public JSONObject toOpenAi() {
        try {
            JSONObject f = new JSONObject();
            f.put("name", name);
            f.put("description", description);
            f.put("parameters", parameters);
            JSONObject t = new JSONObject();
            t.put("type", "function");
            t.put("function", f);
            return t;
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    public static Builder builder(String name, String description) {
        return new Builder(name, description);
    }

    public static final class Builder {
        private final String name;
        private final String description;
        private String category = "通用";
        private int risk = RISK_ASK;
        private boolean readOnly = false;
        private JSONObject schema;
        private final JSONObject properties = new JSONObject();
        private final JSONArray required = new JSONArray();

        Builder(String name, String description) {
            this.name = name;
            this.description = description;
        }

        public Builder category(String c) {
            this.category = c;
            return this;
        }

        public Builder risk(int r) {
            this.risk = r;
            return this;
        }

        public Builder readOnly(boolean ro) {
            this.readOnly = ro;
            if (ro && risk == RISK_DANGER) risk = RISK_SAFE;
            return this;
        }

        public Builder param(String name, String type, String desc) {
            try {
                JSONObject p = new JSONObject();
                p.put("type", type);
                p.put("description", desc);
                properties.put(name, p);
            } catch (Exception ignored) {
            }
            return this;
        }

        public Builder param(String name, String type, String desc, Object enumValues) {
            try {
                JSONObject p = new JSONObject();
                p.put("type", type);
                p.put("description", desc);
                if (enumValues instanceof JSONArray) p.put("enum", enumValues);
                properties.put(name, p);
            } catch (Exception ignored) {
            }
            return this;
        }

        public Builder required(String... names) {
            for (String n : names) required.put(n);
            return this;
        }

        public Builder schema(JSONObject raw) {
            this.schema = raw;
            return this;
        }

        public ToolSpec build() {
            if (schema == null) {
                schema = new JSONObject();
                try {
                    schema.put("type", "object");
                    schema.put("properties", properties);
                    if (required.length() > 0) schema.put("required", required);
                } catch (Exception ignored) {
                }
            }
            return new ToolSpec(this);
        }
    }
}
