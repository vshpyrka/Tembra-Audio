package audio.tembra.data.projects

/**
 * The exact text of `specs/014-drum-sequencer/fixtures/drum-project.json`: the codec's output for
 * `DrumProjectFixture.build()`, frozen on 2026-12-14. The committed fixture must stay byte-identical to this constant
 * (`DrumProjectGoldenFileTest` on the JVM lane proves it); a change here is a document-format change.
 */
internal object DrumProjectGolden {
    val TEXT: String = """
        {
          "formatVersion": 2,
          "project": {
            "id": "5d0c8f1e-7a3b-4c2d-9e6f-1a2b3c4d5e6f",
            "name": "Drum project",
            "description": "",
            "tempo": 96,
            "timeSignature": "3/4",
            "masterVolume": 80,
            "metronomeOn": false,
            "assets": {
              "cccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccc": {
                "fileName": "loop.wav",
                "format": "wav",
                "channels": 2,
                "sampleRate": 48000,
                "frames": 1536000,
                "byteSize": 6144044
              }
            },
            "tracks": [
              {
                "id": "track-1",
                "name": "Bass",
                "colorIndex": 0,
                "gainDb": 0.0,
                "muted": false,
                "soloed": false,
                "clips": [
                  {
                    "id": "clip-1",
                    "assetId": "cccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccc",
                    "startBeats": 3.0,
                    "offsetFrames": 0,
                    "lengthFrames": 1536000,
                    "name": "loop",
                    "tempo": 96,
                    "followsTempo": true
                  }
                ],
                "pan": 0,
                "effects": {
                  "on": true,
                  "chain": []
                }
              },
              {
                "id": "drums-1",
                "name": "Drums",
                "label": "drums",
                "colorIndex": 1,
                "gainDb": 0.0,
                "muted": false,
                "soloed": false,
                "clips": [],
                "pan": 0,
                "effects": {
                  "on": true,
                  "chain": []
                },
                "drums": {
                  "kit": "studio",
                  "swing": 0,
                  "sounds": [
                    {
                      "gainDb": 0.0,
                      "muted": false,
                      "soloed": false
                    },
                    {
                      "gainDb": 0.0,
                      "muted": false,
                      "soloed": false
                    },
                    {
                      "gainDb": 0.0,
                      "muted": false,
                      "soloed": false
                    },
                    {
                      "gainDb": 0.0,
                      "muted": false,
                      "soloed": false
                    },
                    {
                      "gainDb": 0.0,
                      "muted": false,
                      "soloed": false
                    },
                    {
                      "gainDb": 0.0,
                      "muted": false,
                      "soloed": false
                    },
                    {
                      "gainDb": 0.0,
                      "muted": false,
                      "soloed": false
                    },
                    {
                      "gainDb": 0.0,
                      "muted": false,
                      "soloed": false
                    }
                  ],
                  "patternClips": [
                    {
                      "id": "pattern-1",
                      "startBeats": 0.0,
                      "lengthBeats": 12.0,
                      "offsetBars": 0,
                      "name": "Pattern 1",
                      "pattern": {
                        "bars": 1,
                        "rows": {
                          "kick": [
                            "n.....n.s"
                          ],
                          "snare": [
                            "....n.......n...a"
                          ],
                          "closedHat": [
                            "s.s.s.s.s.s.s.s"
                          ]
                        }
                      }
                    },
                    {
                      "id": "pattern-2",
                      "startBeats": 12.0,
                      "lengthBeats": 6.0,
                      "offsetBars": 1,
                      "name": "Pattern 2",
                      "pattern": {
                        "bars": 2,
                        "rows": {
                          "kick": [
                            "n",
                            "a..................s"
                          ],
                          "clap": [
                            "",
                            "......n"
                          ],
                          "crash": [
                            "a",
                            ""
                          ]
                        }
                      }
                    }
                  ]
                }
              },
              {
                "id": "drums-2",
                "name": "Drums 2",
                "label": "drums",
                "colorIndex": 2,
                "gainDb": 0.0,
                "muted": false,
                "soloed": false,
                "clips": [],
                "pan": 0,
                "effects": {
                  "on": true,
                  "chain": []
                },
                "drums": {
                  "kit": "tape",
                  "swing": 33,
                  "sounds": [
                    {
                      "gainDb": 0.0,
                      "muted": false,
                      "soloed": true
                    },
                    {
                      "gainDb": -6.0,
                      "muted": false,
                      "soloed": false
                    },
                    {
                      "gainDb": 0.0,
                      "muted": false,
                      "soloed": false
                    },
                    {
                      "gainDb": 1.5,
                      "muted": true,
                      "soloed": false
                    },
                    {
                      "gainDb": 0.0,
                      "muted": false,
                      "soloed": false
                    },
                    {
                      "gainDb": 0.0,
                      "muted": false,
                      "soloed": false
                    },
                    {
                      "gainDb": 0.0,
                      "muted": false,
                      "soloed": false
                    },
                    {
                      "gainDb": -Infinity,
                      "muted": false,
                      "soloed": false
                    }
                  ],
                  "patternClips": [
                    {
                      "id": "pattern-3",
                      "startBeats": 3.0,
                      "lengthBeats": 9.0,
                      "offsetBars": 3,
                      "name": "Fill",
                      "pattern": {
                        "bars": 4,
                        "rows": {
                          "openHat": [
                            "",
                            "..n",
                            "",
                            ""
                          ],
                          "lowTom": [
                            "n..n",
                            "",
                            "......a",
                            ""
                          ],
                          "highTom": [
                            "",
                            "",
                            "",
                            "s.n.a.......s"
                          ]
                        }
                      }
                    }
                  ]
                }
              }
            ],
            "countIn": "ONE_BAR",
            "masterEffects": {
              "on": true,
              "chain": []
            }
          }
        }
    """.trimIndent() + "\n"
}
