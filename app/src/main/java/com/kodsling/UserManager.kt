package com.kodsling

import android.content.Context
import android.content.SharedPreferences

class UserManager(context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences("kodsling_users", Context.MODE_PRIVATE)

    fun getUsers(): List<String> {
        val raw = prefs.getString("user_list", "") ?: ""
        if (raw.isBlank()) return emptyList()
        return raw.split(",").filter { it.isNotBlank() }
    }

    fun getCurrentUser(): String {
        val current = prefs.getString("active_user", "") ?: ""
        if (current.isNotBlank()) return current
        val users = getUsers()
        return if (users.isNotEmpty()) users.first() else "Player 1"
    }

    fun setCurrentUser(name: String) {
        val trimmed = name.trim()
        if (trimmed.isBlank()) return
        prefs.edit().putString("active_user", trimmed).apply()
    }

    fun addUser(name: String): Boolean {
        val trimmed = name.trim()
        if (trimmed.isBlank()) return false
        val users = getUsers().toMutableList()
        if (users.contains(trimmed)) {
            setCurrentUser(trimmed)
            return true
        }
        if (users.size >= 2) return false
        users.add(trimmed)
        prefs.edit().putString("user_list", users.joinToString(",")).apply()
        setCurrentUser(trimmed)
        return true
    }

    fun deleteUser(name: String) {
        val users = getUsers().toMutableList()
        users.remove(name)
        prefs.edit().putString("user_list", users.joinToString(",")).apply()
        if (getCurrentUser() == name) {
            val next = if (users.isNotEmpty()) users.first() else "Player 1"
            prefs.edit().putString("active_user", next).apply()
        }
    }

    // Per-user game state persistence
    fun getStars(user: String): Int {
        return prefs.getInt("user_${user}_stars", 0)
    }

    fun setStars(user: String, stars: Int) {
        prefs.edit().putInt("user_${user}_stars", stars).apply()
    }

    fun getMode(user: String): Int {
        return prefs.getInt("user_${user}_mode", 0)
    }

    fun setMode(user: String, mode: Int) {
        prefs.edit().putInt("user_${user}_mode", mode).apply()
    }

    fun getRound(user: String): Int {
        return prefs.getInt("user_${user}_round", 0)
    }

    fun setRound(user: String, round: Int) {
        prefs.edit().putInt("user_${user}_round", round).apply()
    }
}
