package dev.local.audioswitch;

interface IRouteService {
    boolean setSpeaker();
    boolean setDefault();
    int getState();
}
