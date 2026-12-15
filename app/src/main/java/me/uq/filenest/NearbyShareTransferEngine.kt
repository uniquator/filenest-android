package me.uq.filenest

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.io.*
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException

class NearbyShareTransferEngine(private val context: Context) {

    private val _progress = MutableStateFlow(NearbyProgress())
    val progress: StateFlow<NearbyProgress> = _progress.asStateFlow()

    private var serverSocket: ServerSocket? = null
    private var clientSocket: Socket? = null
    private var serverJob: Job? = null
    private var clientJob: Job? = null

    @Volatile
    private var isCancelled = false

    fun startServer(expectedPin: String, onFileReceived: (Uri) -> Unit) {
        stopAll()
        isCancelled = false

        serverJob = CoroutineScope(Dispatchers.IO).launch {
            try {
                serverSocket = ServerSocket(NearbyShareUtils.DEFAULT_PORT).apply {
                    reuseAddress = true
                }
                
                _progress.value = NearbyProgress(
                    state = NearbyTransferState.DISCOVERING,
                    message = "Waiting for incoming connection...",
                    pinCode = expectedPin
                )

                while (isActive && !isCancelled) {
                    val socket = try {
                        serverSocket?.accept() ?: break
                    } catch (e: Exception) {
                        break
                    }

                    handleReceiverConnection(socket, expectedPin, onFileReceived)
                }
            } catch (e: Exception) {
                if (!isCancelled) {
                    _progress.value = NearbyProgress(
                        state = NearbyTransferState.FAILED,
                        message = "Server error: ${e.localizedMessage}"
                    )
                }
            }
        }
    }

    private suspend fun handleReceiverConnection(
        socket: Socket,
        expectedPin: String,
        onFileReceived: (Uri) -> Unit
    ) {
        socket.use { sock ->
            val reader = BufferedReader(InputStreamReader(sock.getInputStream()))
            val outputStream = sock.getOutputStream()
            val rawInputStream = sock.getInputStream()

            // 1. Handshake PIN validation
            val handshakeLine = reader.readLine() ?: return
            val handshakeJson = try { JSONObject(handshakeLine) } catch (e: Exception) { return }
            val clientPin = handshakeJson.optString("pin", "")
            val clientDeviceName = handshakeJson.optString("deviceName", "Sender Device")

            val responseJson = JSONObject()
            if (clientPin != expectedPin) {
                responseJson.put("status", "PIN_ERROR")
                responseJson.put("message", "Incorrect 6-digit PIN code")
                outputStream.write((responseJson.toString() + "\n").toByteArray())
                outputStream.flush()
                _progress.value = NearbyProgress(
                    state = NearbyTransferState.FAILED,
                    message = "Connection rejected: Incorrect PIN from $clientDeviceName"
                )
                return
            }

            responseJson.put("status", "PIN_OK")
            outputStream.write((responseJson.toString() + "\n").toByteArray())
            outputStream.flush()

            _progress.value = NearbyProgress(
                state = NearbyTransferState.HANDSHAKE,
                message = "Connected to $clientDeviceName. Ready to receive files...",
                connectedDeviceName = clientDeviceName
            )

            // Loop to handle file transfers from this client
            while (socket.isConnected && !socket.isClosed && !isCancelled) {
                val headerLine = reader.readLine() ?: break
                if (headerLine.isEmpty()) continue

                val headerJson = try { JSONObject(headerLine) } catch (e: Exception) { break }
                val type = headerJson.optString("type", "")

                if (type == "FILE_HEADER") {
                    val fileId = headerJson.getString("fileId")
                    val fileName = headerJson.getString("fileName")
                    val fileSize = headerJson.getLong("fileSize")
                    val totalChunks = headerJson.getInt("totalChunks")
                    val chunkSize = headerJson.optInt("chunkSize", NearbyShareUtils.CHUNK_SIZE_BYTES)

                    // Prepare cache file for this fileId
                    val partialFile = File(context.cacheDir, "nearby_partial_$fileId.tmp")
                    val metaFile = File(context.cacheDir, "nearby_meta_$fileId.json")

                    var existingChunks = 0
                    if (partialFile.exists() && metaFile.exists()) {
                        try {
                            val metaJson = JSONObject(metaFile.readText())
                            existingChunks = metaJson.optInt("completedChunks", 0)
                            // Truncate partial file to valid completed chunks boundary
                            val validLength = existingChunks.toLong() * chunkSize
                            if (partialFile.length() > validLength) {
                                RandomAccessFile(partialFile, "rw").use { raf ->
                                    raf.setLength(validLength)
                                }
                            }
                        } catch (e: Exception) {
                            existingChunks = 0
                            partialFile.delete()
                        }
                    }

                    val lastReceivedIndex = existingChunks - 1
                    val ackJson = JSONObject().apply {
                        put("type", "FILE_HEADER_ACK")
                        put("fileId", fileId)
                        put("lastReceivedChunkIndex", lastReceivedIndex)
                    }
                    outputStream.write((ackJson.toString() + "\n").toByteArray())
                    outputStream.flush()

                    _progress.value = NearbyProgress(
                        state = NearbyTransferState.TRANSFERRING,
                        currentFileName = fileName,
                        totalChunks = totalChunks,
                        transferredBytes = (lastReceivedIndex + 1).coerceAtLeast(0).toLong() * chunkSize,
                        totalBytes = fileSize,
                        message = if (lastReceivedIndex >= 0) "Resuming from packet ${lastReceivedIndex + 2}/$totalChunks" else "Receiving packet 1/$totalChunks",
                        connectedDeviceName = clientDeviceName
                    )

                    var bytesTransferred = (lastReceivedIndex + 1).coerceAtLeast(0).toLong() * chunkSize
                    var startTime = System.currentTimeMillis()

                    // Receive Chunks
                    for (cIndex in (lastReceivedIndex + 1) until totalChunks) {
                        if (isCancelled) break

                        val chunkHeaderLine = reader.readLine() ?: throw SocketException("Connection lost")
                        val chunkHeaderJson = JSONObject(chunkHeaderLine)
                        val length = chunkHeaderJson.getInt("length")

                        // Read binary bytes directly
                        val buffer = ByteArray(8192)
                        var bytesRemaining = length
                        val randomAccessFile = RandomAccessFile(partialFile, "rw")
                        randomAccessFile.seek(cIndex.toLong() * chunkSize)

                        while (bytesRemaining > 0 && !isCancelled) {
                            val readLen = rawInputStream.read(buffer, 0, minOf(buffer.size, bytesRemaining))
                            if (readLen == -1) throw SocketException("Stream closed unexpectedly")
                            randomAccessFile.write(buffer, 0, readLen)
                            bytesRemaining -= readLen
                            bytesTransferred += readLen

                            val elapsedSec = (System.currentTimeMillis() - startTime) / 1000.0
                            val speed = if (elapsedSec > 0) (bytesTransferred / elapsedSec).toLong() else 0L

                            _progress.value = _progress.value.copy(
                                state = NearbyTransferState.TRANSFERRING,
                                currentChunkIndex = cIndex,
                                transferredBytes = bytesTransferred,
                                speedBytesPerSec = speed,
                                message = "Receiving packet ${cIndex + 1}/$totalChunks (10 MB packets)..."
                            )
                        }
                        randomAccessFile.close()

                        // Save metadata progress
                        val newMetaJson = JSONObject().apply {
                            put("fileId", fileId)
                            put("completedChunks", cIndex + 1)
                            put("totalChunks", totalChunks)
                            put("fileName", fileName)
                        }
                        metaFile.writeText(newMetaJson.toString())

                        // Send Chunk ACK
                        val chunkAck = JSONObject().apply {
                            put("type", "CHUNK_ACK")
                            put("chunkIndex", cIndex)
                        }
                        outputStream.write((chunkAck.toString() + "\n").toByteArray())
                        outputStream.flush()
                    }

                    if (!isCancelled && partialFile.length() >= fileSize) {
                        // File transfer completed! Save to destination
                        val savedFile = File(context.cacheDir, fileName)
                        partialFile.copyTo(savedFile, overwrite = true)
                        partialFile.delete()
                        metaFile.delete()

                        val savedUri = Uri.fromFile(savedFile)
                        FileUtils.importFile(context, savedUri) {}
                        onFileReceived(savedUri)

                        _progress.value = _progress.value.copy(
                            state = NearbyTransferState.COMPLETED,
                            transferredBytes = fileSize,
                            message = "File received: $fileName"
                        )
                    }
                }
            }
        }
    }

    fun startClient(
        hostAddress: String,
        pin: String,
        deviceName: String,
        files: List<NearbyFileItem>
    ) {
        stopAll()
        isCancelled = false

        clientJob = CoroutineScope(Dispatchers.IO).launch {
            try {
                _progress.value = NearbyProgress(
                    state = NearbyTransferState.CONNECTING,
                    message = "Connecting to $hostAddress...",
                    totalFiles = files.size
                )

                val socket = Socket(hostAddress, NearbyShareUtils.DEFAULT_PORT)
                clientSocket = socket

                val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
                val outputStream = socket.getOutputStream()
                val rawInputStream = socket.getInputStream()

                // 1. Send Handshake
                val handshakeJson = JSONObject().apply {
                    put("pin", pin)
                    put("deviceName", deviceName)
                }
                outputStream.write((handshakeJson.toString() + "\n").toByteArray())
                outputStream.flush()

                // Read Handshake Response
                val responseLine = reader.readLine() ?: throw SocketException("No response from receiver")
                val responseJson = JSONObject(responseLine)
                if (responseJson.optString("status") != "PIN_OK") {
                    val errMsg = responseJson.optString("message", "Invalid PIN code")
                    _progress.value = NearbyProgress(
                        state = NearbyTransferState.FAILED,
                        message = errMsg
                    )
                    return@launch
                }

                _progress.value = NearbyProgress(
                    state = NearbyTransferState.HANDSHAKE,
                    message = "PIN verified! Starting file transfer...",
                    totalFiles = files.size
                )

                // Transfer files serially
                for ((index, fileItem) in files.withIndex()) {
                    if (isCancelled) break

                    _progress.value = NearbyProgress(
                        state = NearbyTransferState.TRANSFERRING,
                        currentFileName = fileItem.name,
                        currentFileIndex = index,
                        totalFiles = files.size,
                        totalChunks = fileItem.totalChunks,
                        totalBytes = fileItem.size,
                        message = "Sending ${fileItem.name} (File ${index + 1}/${files.size})..."
                    )

                    // 2. Send File Header
                    val headerJson = JSONObject().apply {
                        put("type", "FILE_HEADER")
                        put("fileId", fileItem.fileId)
                        put("fileName", fileItem.name)
                        put("fileSize", fileItem.size)
                        put("totalChunks", fileItem.totalChunks)
                        put("chunkSize", NearbyShareUtils.CHUNK_SIZE_BYTES)
                    }
                    outputStream.write((headerJson.toString() + "\n").toByteArray())
                    outputStream.flush()

                    // Read Header ACK (Check for resumption)
                    val ackLine = reader.readLine() ?: throw SocketException("Connection lost on file header ACK")
                    val ackJson = JSONObject(ackLine)
                    val lastReceivedChunkIndex = ackJson.optInt("lastReceivedChunkIndex", -1)

                    val startChunkIndex = lastReceivedChunkIndex + 1
                    var bytesTransferred = startChunkIndex.toLong() * NearbyShareUtils.CHUNK_SIZE_BYTES
                    val startTime = System.currentTimeMillis()

                    // 3. Serial Packet Transfer (10MB per packet)
                    for (cIndex in startChunkIndex until fileItem.totalChunks) {
                        if (isCancelled) break

                        val offset = cIndex.toLong() * NearbyShareUtils.CHUNK_SIZE_BYTES
                        val bytesToRead = minOf(NearbyShareUtils.CHUNK_SIZE_BYTES.toLong(), fileItem.size - offset).toInt()

                        val chunkHeader = JSONObject().apply {
                            put("type", "CHUNK")
                            put("fileId", fileItem.fileId)
                            put("chunkIndex", cIndex)
                            put("length", bytesToRead)
                        }
                        outputStream.write((chunkHeader.toString() + "\n").toByteArray())
                        outputStream.flush()

                        // Read bytes from file URI and write to socket
                        context.contentResolver.openInputStream(fileItem.uri)?.use { inputStream ->
                            inputStream.skip(offset)
                            val buffer = ByteArray(8192)
                            var remaining = bytesToRead
                            while (remaining > 0 && !isCancelled) {
                                val read = inputStream.read(buffer, 0, minOf(buffer.size, remaining))
                                if (read == -1) break
                                outputStream.write(buffer, 0, read)
                                remaining -= read
                                bytesTransferred += read

                                val elapsedSec = (System.currentTimeMillis() - startTime) / 1000.0
                                val speed = if (elapsedSec > 0) (bytesTransferred / elapsedSec).toLong() else 0L

                                _progress.value = _progress.value.copy(
                                    currentChunkIndex = cIndex,
                                    transferredBytes = bytesTransferred,
                                    speedBytesPerSec = speed,
                                    message = "Sending packet ${cIndex + 1}/${fileItem.totalChunks} (10 MB packets)..."
                                )
                            }
                        }
                        outputStream.flush()

                        // Read Chunk ACK
                        val chunkAckLine = reader.readLine() ?: throw SocketException("Lost connection while waiting for chunk ACK")
                        val chunkAckJson = JSONObject(chunkAckLine)
                        if (chunkAckJson.optInt("chunkIndex") != cIndex) {
                            throw IOException("Packet ACK mismatch for index $cIndex")
                        }
                    }
                }

                if (!isCancelled) {
                    _progress.value = NearbyProgress(
                        state = NearbyTransferState.COMPLETED,
                        message = "All ${files.size} file(s) sent successfully!"
                    )
                }

            } catch (e: Exception) {
                if (!isCancelled) {
                    _progress.value = NearbyProgress(
                        state = NearbyTransferState.FAILED,
                        message = "Transfer error: ${e.localizedMessage}"
                    )
                }
            }
        }
    }

    fun stopAll() {
        isCancelled = true
        serverJob?.cancel()
        clientJob?.cancel()
        try { serverSocket?.close() } catch (e: Exception) {}
        try { clientSocket?.close() } catch (e: Exception) {}
        serverSocket = null
        clientSocket = null
        _progress.value = NearbyProgress(state = NearbyTransferState.IDLE)
    }
}
