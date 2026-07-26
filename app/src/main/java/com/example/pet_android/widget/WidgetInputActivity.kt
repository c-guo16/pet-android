package com.example.pet_android.widget

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import com.example.pet_android.MainActivity
import com.example.pet_android.R

/**
 * A lightweight dialog-style Activity that provides a text input field
 * for the desktop widget. When the user types a message and taps "Send",
 * it launches MainActivity with the message, which will be auto-sent
 * to the Aya (丸山彩) agent.
 */
class WidgetInputActivity : Activity() {

    companion object {
        const val EXTRA_WIDGET_MESSAGE = "widget_message"
        const val EXTRA_AGENT_ID = "widget_agent_id"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_widget_input)

        // Make the activity look like a dialog
        setupDialogWindow()

        val inputField = findViewById<EditText>(R.id.input_message)
        val btnCancel = findViewById<Button>(R.id.btn_cancel)
        val btnSend = findViewById<Button>(R.id.btn_send)

        // Auto-focus the input field and show keyboard
        inputField.requestFocus()
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)

        // Handle IME "Send" action
        inputField.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                sendMessage(inputField.text.toString().trim())
                true
            } else {
                false
            }
        }

        // Cancel button
        btnCancel.setOnClickListener {
            finish()
        }

        // Send button
        btnSend.setOnClickListener {
            sendMessage(inputField.text.toString().trim())
        }
    }

    private fun setupDialogWindow() {
        // Make the window look like a floating dialog
        val params = window.attributes
        params.width = WindowManager.LayoutParams.MATCH_PARENT
        params.height = WindowManager.LayoutParams.WRAP_CONTENT
        params.gravity = Gravity.CENTER
        params.dimAmount = 0.5f
        window.attributes = params
        window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
    }

    private fun sendMessage(text: String) {
        if (text.isEmpty()) {
            finish()
            return
        }

        // Launch MainActivity with the message
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_WIDGET_MESSAGE, text)
            putExtra(EXTRA_AGENT_ID, "aya") // Always send to 丸山彩
        }
        startActivity(intent)
        finish()
    }
}
