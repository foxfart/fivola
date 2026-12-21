// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.tools

import io.github.foxfart.fivola.heos.HeosClient
import io.github.foxfart.fivola.heos.HeosDiscovery
import io.github.foxfart.fivola.heos.HeosStateRepository
import io.github.foxfart.fivola.heos.HeosEvent
import io.github.foxfart.fivola.heos.HeosLineConnection
import io.github.foxfart.fivola.heos.HeosMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import java.net.DatagramPacket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.time.LocalTime

/**
 * Desktop tool for manual HEOS CLI experiments from a computer in the same LAN.
 *
 *   heos-cli discover [searchTarget]        list SSDP responders that accept TCP on the HEOS port
 *   heos-cli <host> [command ...]           send the given commands, print everything for a while
 *   heos-cli <host>                         interactive: one command per line from stdin
 *   heos-cli watch <host> [seconds]         log change events plus details (read-only)
 *   heos-cli state [host|auto] [seconds]    live state via discovery + HeosStateRepository
 *   heos-cli selftest <host> [pid]          HeosClient check; with pid: volume +1 and back
 *
 * Commands are passed through unchanged, so their syntax is whatever the official
 * specification says. Options: --wait <seconds> (default 3) for non-interactive mode.
 */
fun main(args: Array<String>) {
    System.setOut(java.io.PrintStream(java.io.FileOutputStream(java.io.FileDescriptor.out), true, "UTF-8"))
    if (args.isEmpty()) {
        println("usage: heos-cli discover [searchTarget] | heos-cli <host> [--wait s] [command ...]")
        return
    }
    if (args[0] == "discover") {
        discover(args.getOrElse(1) { "ssdp:all" })
        return
    }
    if (args[0] == "state") {
        runBlocking { stateWatch(args.getOrNull(1)?.takeIf { it != "auto" }, args.getOrElse(2) { "60" }.toLong()) }
        return
    }
    if (args[0] == "selftest") {
        runBlocking { selfTest(args[1], args.getOrNull(2)?.toInt()) }
        return
    }
    if (args[0] == "watch") {
        runBlocking { watch(args[1], args.getOrElse(2) { "600" }.toLong()) }
        return
    }
    val host = args[0]
    var waitSeconds = 3L
    val commands = mutableListOf<String>()
    var i = 1
    while (i < args.size) {
        if (args[i] == "--wait") {
            waitSeconds = args[i + 1].toLong(); i += 2
        } else {
            commands += args[i]; i++
        }
    }
    runBlocking { session(host, commands, waitSeconds) }
}

private val pretty = Json { prettyPrint = true }

private suspend fun session(host: String, commands: List<String>, waitSeconds: Long) = kotlinx.coroutines.coroutineScope {
    val conn = HeosLineConnection(host)
    conn.connect()
    println("# connected to $host:${HeosLineConnection.DEFAULT_PORT}")
    val reader = launch {
        conn.lines().collect { line -> printLine(line) }
        println("# connection closed by device")
    }
    if (commands.isNotEmpty()) {
        for (cmd in commands) {
            println(">> $cmd")
            conn.send(cmd)
            delay(300)
        }
        delay(waitSeconds * 1000)
    } else {
        println("# type commands, empty line or EOF to quit")
        launch(Dispatchers.IO) {
            while (true) {
                val cmd = readlnOrNull()?.trim()
                if (cmd.isNullOrEmpty()) break
                println(">> $cmd")
                conn.send(cmd)
            }
        }.join()
    }
    conn.close()
    reader.cancel()
}

/**
 * Runs discovery (unless [host] is given) and the [HeosStateRepository], printing a summary
 * line per player and group whenever the state changes.
 */
private suspend fun stateWatch(host: String?, seconds: Long) = kotlinx.coroutines.coroutineScope {
    val target = host ?: HeosDiscovery.discover().also { println("# discovered: $it") }.firstOrNull()
        ?: return@coroutineScope println("# no HEOS device found")
    val client = HeosClient(this)
    val repo = HeosStateRepository(client, this)
    repo.start()
    client.start(target)
    val printer = launch {
        repo.state.collect { s ->
            println("# ${LocalTime.now().withNano(0)} connected=${s.connected} synced=${s.synced}")
            s.players.values.forEach { p ->
                val np = p.nowPlaying
                println("  player ${p.player.name.trim()} pid=${p.player.pid} gid=${p.player.gid} ${p.playState} vol=${p.volume} sid=${np?.sid} '${np?.song}' / '${np?.artist}'")
            }
            s.groups.values.forEach { g ->
                println("  group  ${g.name.trim()} gid=${g.gid} vol=${s.groupVolumes[g.gid]} members=${g.members.map { it.pid }}")
            }
        }
    }
    delay(seconds * 1000)
    printer.cancel()
    repo.stop()
    client.stop()
}

/**
 * Exercises [HeosClient] against a real device: lists players and groups, then (if [pid] is
 * given) raises that player's volume by 1, waits for the change event and restores the old level.
 */
private suspend fun selfTest(host: String, pid: Int?) = kotlinx.coroutines.coroutineScope {
    val client = HeosClient(this)
    client.start(host)
    kotlinx.coroutines.withTimeout(10_000) {
        client.connectionState.first { it is HeosClient.ConnectionState.Connected }
    }
    println("# connected: ${client.connectionState.value}")
    client.getPlayers().forEach { println("player $it") }
    client.getGroups().forEach { println("group  $it") }
    if (pid != null) {
        println("now playing: ${client.getNowPlaying(pid)}")
        println("play state:  ${client.getPlayState(pid)}")
        client.registerForChangeEvents(true)
        val old = client.getPlayerVolume(pid)
        val target = if (old < 100) old + 1 else old - 1
        val event = async {
            kotlinx.coroutines.withTimeout(5_000) {
                client.events.first { it is HeosEvent.PlayerVolumeChanged && it.pid == pid && it.volume.level == target }
            }
        }
        delay(200)
        println("volume $old -> $target")
        client.setPlayerVolume(pid, target)
        println("event:  ${event.await()}")
        println("read back: ${client.getPlayerVolume(pid)}")
        client.setPlayerVolume(pid, old)
        delay(300)
        println("restored: ${client.getPlayerVolume(pid)}")
        client.registerForChangeEvents(false)
    }
    client.stop()
}

/**
 * Registers for change events and, whenever something changes, asks for the details
 * (now playing media, play state, groups). Runs for [seconds], read-only.
 */
private suspend fun watch(host: String, seconds: Long) = kotlinx.coroutines.coroutineScope {
    val conn = HeosLineConnection(host)
    conn.connect()
    println("# watching $host for $seconds s")
    val reader = launch {
        conn.lines().collect { line ->
            printLine(line)
            val msg = HeosMessage.parse(line) ?: return@collect
            val pid = msg.messageParameters()["pid"]
            when (msg.command) {
                "event/player_now_playing_changed", "event/player_state_changed" -> if (pid != null) {
                    conn.send("heos://player/get_now_playing_media?pid=$pid")
                    conn.send("heos://player/get_play_state?pid=$pid")
                }
                "event/groups_changed", "event/players_changed" -> {
                    conn.send("heos://player/get_players")
                    conn.send("heos://group/get_groups")
                }
            }
        }
    }
    conn.send("heos://player/get_players")
    conn.send("heos://group/get_groups")
    conn.send("heos://system/register_for_change_events?enable=on")
    delay(seconds * 1000)
    conn.close()
    reader.cancel()
}

private fun printLine(line: String) {
    val msg = HeosMessage.parse(line)
    val time = LocalTime.now().withNano(0)
    if (msg == null) {
        println("<< [$time] (unparsed) $line")
        return
    }
    val kind = if (msg.isEvent) "EVENT" else "RESP"
    println("<< [$time] $kind ${msg.command} result=${msg.result} message=${msg.message}")
    msg.payload?.let { println(pretty.encodeToString(JsonElement.serializer(), it).prependIndent("     ")) }
}

/** Generic SSDP M-SEARCH, then probe each responder on the HEOS TCP port. */
private fun discover(searchTarget: String) {
    val group = InetAddress.getByName("239.255.255.250")
    val request = buildString {
        append("M-SEARCH * HTTP/1.1\r\n")
        append("HOST: 239.255.255.250:1900\r\n")
        append("MAN: \"ssdp:discover\"\r\n")
        append("MX: 2\r\n")
        append("ST: $searchTarget\r\n\r\n")
    }.toByteArray()
    val responders = linkedMapOf<String, MutableSet<String>>()
    MulticastSocket().use { sock ->
        sock.soTimeout = 3_000
        repeat(2) { sock.send(DatagramPacket(request, request.size, group, 1900)) }
        val buf = ByteArray(4096)
        try {
            while (true) {
                val packet = DatagramPacket(buf, buf.size)
                sock.receive(packet)
                val text = String(packet.data, 0, packet.length)
                val st = text.lineSequence().firstOrNull { it.startsWith("ST:", true) }?.substringAfter(':')?.trim()
                responders.getOrPut(packet.address.hostAddress) { linkedSetOf() }.add(st ?: "?")
            }
        } catch (_: SocketTimeoutException) {
        }
    }
    println("# ${responders.size} SSDP responders for ST=$searchTarget")
    for ((ip, sts) in responders) {
        val heos = probe(ip, HeosLineConnection.DEFAULT_PORT)
        println("$ip  port ${HeosLineConnection.DEFAULT_PORT} ${if (heos) "OPEN" else "closed"}")
        sts.forEach { println("    ST: $it") }
    }
}

private fun probe(ip: String, port: Int): Boolean = try {
    Socket().use { it.connect(InetSocketAddress(ip, port), 800); true }
} catch (_: Exception) {
    false
}
