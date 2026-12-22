package audio.tembra.data.projects

/**
 * The exact text of `specs/015-automation/fixtures/automation-project.json`: the codec's output for
 * `AutomationProjectFixture.build()`, frozen on 2026-12-22. The committed fixture must stay byte-identical to this
 * constant (`AutomationProjectGoldenFileTest` on the JVM lane proves it); a change here is a document-format change.
 */
internal object AutomationProjectGolden {
    val TEXT: String = """
        {
          "formatVersion": 3,
          "project": {
            "id": "7c1d2e3f-4a5b-4c6d-8e7f-9a0b1c2d3e4f",
            "name": "Automation project",
            "description": "",
            "tempo": 120,
            "timeSignature": "4/4",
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
                "name": "Vocal",
                "colorIndex": 0,
                "gainDb": 0.0,
                "muted": false,
                "soloed": false,
                "clips": [
                  {
                    "id": "clip-1",
                    "assetId": "cccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccc",
                    "startBeats": 0.0,
                    "offsetFrames": 0,
                    "lengthFrames": 1536000,
                    "name": "loop",
                    "tempo": 120,
                    "followsTempo": true
                  }
                ],
                "pan": 0,
                "effects": {
                  "on": true,
                  "chain": [
                    {
                      "id": "fx-eq",
                      "type": "eq",
                      "on": true,
                      "settings": {
                        "bands": [
                          {
                            "on": true,
                            "type": "lowShelf",
                            "frequency": 100.0,
                            "gain": 0.0,
                            "width": 1.0,
                            "slope": "db12"
                          },
                          {
                            "on": true,
                            "type": "bell",
                            "frequency": 400.0,
                            "gain": 0.0,
                            "width": 1.0,
                            "slope": "db12"
                          },
                          {
                            "on": true,
                            "type": "bell",
                            "frequency": 2500.0,
                            "gain": 0.0,
                            "width": 1.0,
                            "slope": "db12"
                          },
                          {
                            "on": true,
                            "type": "highShelf",
                            "frequency": 8000.0,
                            "gain": 0.0,
                            "width": 1.0,
                            "slope": "db12"
                          }
                        ]
                      },
                      "automation": [
                        {
                          "setting": "frequency",
                          "band": 2,
                          "on": true,
                          "points": [
                            {
                              "beats": 16.0,
                              "value": 400.0,
                              "bend": {
                                "x": 0.5,
                                "y": 0.1
                              }
                            },
                            {
                              "beats": 24.0,
                              "value": 6000.0
                            }
                          ]
                        },
                        {
                          "setting": "gain",
                          "band": 3,
                          "on": false,
                          "points": [
                            {
                              "beats": 0.0,
                              "value": -3.0
                            },
                            {
                              "beats": 8.0,
                              "value": 3.0
                            }
                          ]
                        }
                      ]
                    },
                    {
                      "id": "fx-comp",
                      "type": "compressor",
                      "on": false,
                      "settings": {
                        "threshold": -18.0,
                        "ratio": 4.0,
                        "attack": 10.0,
                        "release": 150.0,
                        "knee": 6.0,
                        "makeup": 0.0
                      },
                      "automation": [
                        {
                          "setting": "ratio",
                          "on": true,
                          "points": [
                            {
                              "beats": 4.0,
                              "value": 2.0
                            },
                            {
                              "beats": 12.0,
                              "value": 8.0
                            }
                          ]
                        }
                      ]
                    },
                    {
                      "id": "fx-later",
                      "type": "shimmer",
                      "on": true,
                      "settings": {
                        "amount": 0.5
                      },
                      "automation": [
                        {
                          "setting": "amount",
                          "on": true,
                          "points": [
                            {
                              "beats": 8.0,
                              "value": 0.75
                            }
                          ]
                        }
                      ]
                    }
                  ]
                },
                "automation": [
                  {
                    "setting": "volume",
                    "on": true,
                    "points": [
                      {
                        "beats": 0.0,
                        "value": -Infinity
                      },
                      {
                        "beats": 8.0,
                        "value": 0.0
                      },
                      {
                        "beats": 32.0,
                        "value": 0.0
                      },
                      {
                        "beats": 32.0,
                        "value": -6.0
                      }
                    ]
                  },
                  {
                    "setting": "pan",
                    "on": false,
                    "points": [
                      {
                        "beats": 0.0,
                        "value": -100.0,
                        "bend": {
                          "x": 0.25,
                          "y": 1.0
                        }
                      },
                      {
                        "beats": 16.0,
                        "value": 100.0
                      }
                    ]
                  },
                  {
                    "setting": "width",
                    "on": false,
                    "points": [
                      {
                        "beats": 4.0,
                        "value": 0.25
                      }
                    ]
                  }
                ]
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
                      "lengthBeats": 16.0,
                      "offsetBars": 0,
                      "name": "Pattern 1",
                      "pattern": {
                        "bars": 1,
                        "rows": {}
                      }
                    }
                  ]
                },
                "automation": [
                  {
                    "setting": "pan",
                    "on": true,
                    "points": [
                      {
                        "beats": 2.0,
                        "value": 35.5
                      }
                    ]
                  }
                ]
              },
              {
                "id": "track-3",
                "name": "Guitar",
                "colorIndex": 2,
                "gainDb": 0.0,
                "muted": false,
                "soloed": false,
                "clips": [],
                "pan": 0,
                "effects": {
                  "on": true,
                  "chain": []
                }
              }
            ],
            "countIn": "ONE_BAR",
            "masterEffects": {
              "on": true,
              "chain": [
                {
                  "id": "fx-reverb",
                  "type": "reverb",
                  "on": true,
                  "settings": {
                    "decay": 1.8,
                    "preDelay": 20.0,
                    "damping": 0.4,
                    "mix": 0.25
                  },
                  "automation": [
                    {
                      "setting": "mix",
                      "on": true,
                      "points": [
                        {
                          "beats": 0.0,
                          "value": 0.0
                        },
                        {
                          "beats": 64.0,
                          "value": 0.4
                        }
                      ]
                    },
                    {
                      "setting": "shimmer",
                      "band": 1,
                      "on": false,
                      "points": [
                        {
                          "beats": 4.0,
                          "value": 0.25
                        }
                      ]
                    }
                  ]
                },
                {
                  "id": "fx-delay",
                  "type": "delay",
                  "on": true,
                  "settings": {
                    "sync": false,
                    "note": "1/4",
                    "timeMs": 350.0,
                    "feedback": 0.35,
                    "damping": 0.3,
                    "pingPong": false,
                    "mix": 0.3
                  },
                  "automation": [
                    {
                      "setting": "timeMs",
                      "on": true,
                      "points": [
                        {
                          "beats": 8.0,
                          "value": 125.0,
                          "bend": {
                            "x": 0.0,
                            "y": 0.0
                          }
                        },
                        {
                          "beats": 16.0,
                          "value": 500.0
                        }
                      ]
                    }
                  ]
                },
                {
                  "id": "fx-drive",
                  "type": "distortion",
                  "on": true,
                  "settings": {
                    "character": "tube",
                    "drive": 0.35,
                    "tone": 8000.0,
                    "mix": 1.0,
                    "output": 0.0
                  },
                  "automation": [
                    {
                      "setting": "drive",
                      "on": false,
                      "points": [
                        {
                          "beats": 1.5,
                          "value": 0.35
                        }
                      ]
                    }
                  ]
                }
              ]
            },
            "masterAutomation": [
              {
                "setting": "volume",
                "on": true,
                "points": [
                  {
                    "beats": 0.0,
                    "value": 80.0
                  },
                  {
                    "beats": 60.0,
                    "value": 80.0,
                    "bend": {
                      "x": 1.0,
                      "y": 0.0
                    }
                  },
                  {
                    "beats": 64.0,
                    "value": 0.0
                  }
                ]
              },
              {
                "setting": "width",
                "on": false,
                "points": [
                  {
                    "beats": 4.0,
                    "value": 0.25
                  }
                ]
              },
              {
                "setting": "tilt",
                "on": true,
                "points": [
                  {
                    "beats": 4.0,
                    "value": 0.25
                  }
                ]
              }
            ]
          }
        }
    """.trimIndent() + "\n"
}
