package com.subaru.canbox;

import java.util.EnumMap;
import java.util.Map;

/**
 * Типобезопасные команды управления элементами 3D-модели авто и маппинг
 * команд -> именованные glTF-клипы модели. Источник команд вынесен за
 * интерфейс: сейчас — кнопки вкладки «Авто» и живой CAN, позже можно
 * подключить внешний источник без изменения рендерера.
 */
public enum VehicleCommand {
    DOOR_FL, DOOR_FR, DOOR_RL, DOOR_RR, TAILGATE,
    PARKING_LIGHTS, HEADLIGHTS, BRAKE_LIGHTS,
    TURN_LEFT, TURN_RIGHT;

    /** Клип для команды: enabled=true — открыть/включить, false — закрыть/выключить. */
    public static String clipFor(VehicleCommand cmd, boolean enabled) {
        switch (cmd) {
            case DOOR_FL: return enabled ? "Door_FL_Open" : "Door_FL_Close";
            case DOOR_FR: return enabled ? "Door_FR_Open" : "Door_FR_Close";
            case DOOR_RL: return enabled ? "Door_RL_Open" : "Door_RL_Close";
            case DOOR_RR: return enabled ? "Door_RR_Open" : "Door_RR_Close";
            case TAILGATE: return enabled ? "Tailgate_Open" : "Tailgate_Close";
            case PARKING_LIGHTS: return enabled ? "Parking_Lights_On" : "Parking_Lights_Off";
            case HEADLIGHTS: return enabled ? "Headlights_On" : "Headlights_Off";
            case BRAKE_LIGHTS: return enabled ? "Brake_Lights_On" : "Brake_Lights_Off";
            case TURN_LEFT: return enabled ? "Turn_Left" : "Turn_Left_Off";
            case TURN_RIGHT: return enabled ? "Turn_Right" : "Turn_Right_Off";
            default: return null;
        }
    }

    /** Циклические клипы (поворотники); остальные — LoopOnce с удержанием финала. */
    public static boolean isLoopClip(String name) {
        return "Turn_Left".equals(name) || "Turn_Right".equals(name);
    }

    /** Желаемое состояние из живого CAN-состояния авто. */
    public static Map<VehicleCommand, Boolean> fromCarState(CarState s) {
        Map<VehicleCommand, Boolean> m = new EnumMap<>(VehicleCommand.class);
        m.put(DOOR_FL, s.isDoorOpen(0));
        m.put(DOOR_FR, s.isDoorOpen(1));
        m.put(DOOR_RL, s.isDoorOpen(2));
        m.put(DOOR_RR, s.isDoorOpen(3));
        m.put(TAILGATE, s.isDoorOpen(4));
        m.put(PARKING_LIGHTS, s.parkLights == 1);
        m.put(HEADLIGHTS, s.nearLights == 1);
        m.put(BRAKE_LIGHTS, s.brakeSwitch == 1 || s.brakePedalPct > 2);
        boolean hazard = s.hazard == 1;
        m.put(TURN_LEFT, s.turnLeft == 1 || hazard);
        m.put(TURN_RIGHT, s.turnRight == 1 || hazard);
        return m;
    }

    /** Отдельный интерфейс источника команд — подключается позже (BT/USB/т.п.). */
    public interface Source {
        Map<VehicleCommand, Boolean> poll();
    }
}
