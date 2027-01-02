package com.miui.home.miclaw

import android.app.KeyguardManager
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Binder
import android.os.Process
import com.aios.apptoolsdk.aidl.IAppToolProvider
import com.miui.home.R
import com.miui.home.home
import com.miui.home.launcher.Launcher
import com.miui.home.launcher.launcherPreferences
import com.miui.home.model.Preference
import com.miui.home.model.internationalBuild
import com.miui.home.settings.contentCenterInstalled
import org.json.JSONArray
import org.json.JSONObject

class LauncherToolService : Service() {
    private val provider = object : IAppToolProvider.Stub() {
        override fun handleRequest(request: String?): String {
            val json = runCatching { JSONObject(request.orEmpty()) }.getOrNull()
            val id = when (val raw = json?.opt("id")) {
                is Int, is Long -> raw
                else -> 0
            }
            val response = JSONObject().put("jsonrpc", "2.0").put("id", id)
            fun error(code: Int, message: String): String {
                val reason = JSONObject().put("code", code).put("message", message)
                return response.put("error", reason).toString()
            }
            fun result(text: String, failed: Boolean = false): String {
                val content = JSONArray().put(JSONObject().put("type", "text").put("text", text))
                val body = JSONObject().put("content", content).put("isError", failed)
                return response.put("result", body).toString()
            }
            if (json == null) return error(-32603, "Internal error: JSON parse error")
            val method = json.optString("method")
            if (method != "tools/call") return error(-32601, "Method not found: $method")
            val params = json.optJSONObject("params") ?: run {
                response.put("id", 0)
                return error(-32603, getString(R.string.home_tool_no_params))
            }
            val name = params.optString("name")
            if (name != "home_settings") return error(-32602, getString(R.string.home_tool_unknown, name))
            val arguments = params.optJSONObject("arguments")
            val action = arguments?.optString("action").orEmpty()
            val target = arguments?.optString("target").orEmpty()
            if (action != "get" && action != "set") return result(getString(R.string.home_tool_action, action), true)
            if (target !in Preference.toolKeys) return result(getString(R.string.home_tool_setting, target), true)
            val writesSetting = action == "set" && target != Preference.GRID
            if ((writesSetting && !authorized()) || getSystemService(KeyguardManager::class.java).isDeviceLocked) {
                return error(-32001, "Access denied")
            }

            val token = Binder.clearCallingIdentity()
            return try {
                val before = home.load()
                if (action == "get") return result(before.get(target))
                if (target == Preference.GRID) {
                    // The grid command delegates the choice and confirmation to HOME.
                    val saved = launcherPreferences.edit().putBoolean(Launcher.PREVIEW_CELLS, true).commit()
                    if (!saved) return result(getString(R.string.save_failed), true)
                    return result(getString(R.string.home_tool_grid_preview))
                }
                val requested = arguments?.opt("value") as? String
                if (requested.isNullOrEmpty()) return result(getString(R.string.home_tool_empty), true)
                val value = if (target in Preference.toggles) requested.trim().lowercase() else requested
                val problem = validate(target, value)
                if (problem != null) return result(problem, true)
                val updated = home.change { requireNotNull(it.setting(target, value)) }
                result(getString(R.string.home_tool_updated, target, updated.get(target)))
            } catch (_: Exception) {
                result(getString(R.string.save_failed), true)
            } finally {
                Binder.restoreCallingIdentity(token)
            }
        }
    }

    private fun validate(target: String, value: String): String? {
        if (target in Preference.toggles) {
            return if (value.toBooleanStrictOrNull() == null) getString(R.string.home_tool_boolean, target) else null
        }
        val choices = when {
            target != Preference.UP -> Preference.choices.getValue(target)
            !internationalBuild -> listOf("content_center", "no_action")
            launcherPreferences.all["pref_key_swipe_up_setting_state"]?.toString() == "2" -> listOf("global_search", "no_action")
            else -> Preference.choices.getValue(target)
        }
        if (value !in choices) {
            if (target == Preference.NO_WORD) return getString(R.string.home_tool_caption)
            return getString(R.string.home_tool_choice, target, value, JSONArray(choices).toString())
        }
        if (target == Preference.UP && value == "content_center" && !contentCenterInstalled()) {
            return getString(R.string.home_tool_content_missing)
        }
        return null
    }

    private fun authorized(): Boolean {
        val caller = Binder.getCallingUid()
        return caller == Process.myUid() || caller == Process.SYSTEM_UID ||
            checkCallingPermission("android.permission.EXECUTE_APP_FUNCTIONS_SYSTEM") == PackageManager.PERMISSION_GRANTED ||
            checkCallingPermission("miui.permission.USE_INTERNAL_GENERAL_API") == PackageManager.PERMISSION_GRANTED
    }

    override fun onBind(intent: Intent) = provider.asBinder()
}
