#!/usr/bin/env python3
"""Test LFM3-Audio speech, a simulated volume tool, and audio output on a local socket."""
import argparse
import base64
import json
import subprocess
import wave

from websockets.sync.client import unix_connect


def request_audio(rate):
    # Fixed synthetic utterance. No microphone, device access or outgoing network.
    return subprocess.check_output([
        "ffmpeg", "-loglevel", "error", "-f", "lavfi", "-i",
        "flite=text=Please set the volume to fifty percent.:voice=slt",
        "-ar", str(rate), "-ac", "1", "-f", "s16le", "-",
    ])


def probe(ws):
    def send(kind, **fields):
        ws.send(json.dumps({"type": kind, **fields}))

    def receive():
        event = json.loads(ws.recv(timeout=90))
        if event["type"] == "error":
            raise RuntimeError(event["error"])
        return event

    formats = receive()["session"]["audio"]
    rate = formats["input"]["format"]["rate"]
    output_rate = formats["output"]["format"]["rate"]
    tool = {
        "type": "function", "name": "set_volume",
        "description": "Set the device speaker volume.",
        "parameters": {
            "type": "object", "required": ["volume"],
            "properties": {"volume": {"type": "integer", "description": "Volume from 0 to 100."}},
        },
    }
    send("session.update", session={
        "type": "realtime", "tools": [tool], "max_output_tokens": 192,
        "instructions": "Respond with function calls, and interleaved text and audio.\n\nList of tools:",
    })
    if receive()["type"] != "session.updated":
        raise RuntimeError("Session configuration was not acknowledged")
    pcm = request_audio(rate)
    for i in range(0, len(pcm), rate // 5):
        send("input_audio_buffer.append", audio=base64.b64encode(pcm[i:i + rate // 5]).decode())
    send("input_audio_buffer.commit")
    send("response.create")
    called = False
    audio = bytearray()
    while True:
        event = receive()
        kind = event["type"]
        if kind == "response.output_audio.delta":
            audio.extend(base64.b64decode(event["delta"]))
        elif kind == "response.output_text.delta":
            print(event["delta"], end="", flush=True)
        elif kind == "response.done":
            result = event["response"]
            calls = [item for item in result["output"] if item["type"] == "function_call"]
            if not calls:
                if not called or not audio or result.get("status") != "completed":
                    raise RuntimeError("Missing tool call, spoken reply or completion")
                print(f"\nReceived {len(audio)/(2*output_rate):.2f}s of reply audio.")
                return audio, output_rate
            if called or len(calls) != 1:
                raise RuntimeError("Unexpected additional calls")
            call = calls[0]
            print("\nSimulated only:", call["name"], call["arguments"])
            if call["name"] != "set_volume" or json.loads(call["arguments"]) != {"volume": 50}:
                raise RuntimeError("Unexpected tool or arguments")
            called = True
            audio.clear()
            send("conversation.item.create", item={
                "type": "function_call_output", "call_id": call["call_id"],
                "output": json.dumps({"volume": 50}),
            })
            send("response.create")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("socket", help="Path to the test llama-server Unix socket")
    parser.add_argument("--wav", help="Optional output file for the spoken reply")
    args = parser.parse_args()
    with unix_connect(args.socket, "ws://localhost/v1/realtime", ping_interval=None) as conn:
        reply, hz = probe(conn)
    if args.wav:
        with wave.open(args.wav, "wb") as out:
            out.setparams((1, 2, hz, 0, "NONE", "NONE"))
            out.writeframes(reply)
