package com.vscodemobile.agent;

import org.json.JSONObject;

/** 工具执行函数：接收 JSON 参数与上下文，返回文本结果。 */
public interface ToolHandler {
    String execute(JSONObject args, ToolContext tc) throws Exception;
}
