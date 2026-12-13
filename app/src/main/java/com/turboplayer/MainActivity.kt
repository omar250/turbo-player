package com.turboplayer

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.text.InputType
import android.view.View
import android.widget.EditText
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.turboplayer.databinding.ActivityMainBinding
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private val adapter = VideoAdapter { play(it.uri, it.title) }

    private val videoPermission: String =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_VIDEO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) loadVideos() else showPermissionPanel()
        }

    private val pickLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            uri?.let { play(it, null) }
        }

    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.list.layoutManager = LinearLayoutManager(this)
        binding.list.adapter = adapter
        binding.btnOpenFile.setOnClickListener { pickLauncher.launch(arrayOf("video/*")) }
        binding.btnOpenLink.setOnClickListener { showLinkDialog() }
        binding.btnGrant.setOnClickListener { permissionLauncher.launch(videoPermission) }
    }

    override fun onStart() {
        super.onStart()
        val granted = ContextCompat.checkSelfPermission(this, videoPermission) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) loadVideos() else showPermissionPanel()
    }

    private fun loadVideos() {
        binding.permissionPanel.visibility = View.GONE
        thread {
            val videos = VideoRepository.load(this)
            runOnUiThread {
                adapter.submit(videos)
                binding.list.visibility = if (videos.isEmpty()) View.GONE else View.VISIBLE
                binding.emptyText.visibility = if (videos.isEmpty()) View.VISIBLE else View.GONE
            }
        }
    }

    private fun showPermissionPanel() {
        binding.list.visibility = View.GONE
        binding.emptyText.visibility = View.GONE
        binding.permissionPanel.visibility = View.VISIBLE
    }

    private fun showLinkDialog() {
        val input = EditText(this).apply {
            hint = getString(R.string.link_hint)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setSingleLine()
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.open_link)
            .setView(input)
            .setPositiveButton(R.string.play) { _, _ ->
                val url = input.text.toString().trim()
                if (url.startsWith("http://") || url.startsWith("https://")) {
                    play(url.toUri(), null)
                } else {
                    Toast.makeText(this, R.string.link_invalid, Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun play(uri: Uri, title: String?) {
        val intent = Intent(this, PlayerActivity::class.java).apply {
            data = uri
            putExtra(PlayerActivity.EXTRA_TITLE, title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(intent)
    }
}
