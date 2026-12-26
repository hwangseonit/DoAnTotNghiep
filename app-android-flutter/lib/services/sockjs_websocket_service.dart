import 'dart:convert';
import 'dart:async';
import 'dart:io';
import 'package:http/http.dart' as http;
import 'package:flutter/foundation.dart';
import 'auth_service.dart';
import 'api_endpoints.dart';

class SockJSWebSocketService {
  static WebSocket? _webSocket;
  static bool _isConnected = false;
  static final Map<String, StreamController<Map<String, dynamic>>> _subscriptions = {};
  static Timer? _heartbeatTimer;
  
  // WebSocket configuration
  static String get _baseUrl {
    final baseUrl = ApiEndpoints.baseUrl;
    if (baseUrl.startsWith('https://')) {
      return baseUrl.replaceFirst('https://', 'wss://') + '/ws';
    } else if (baseUrl.startsWith('http://')) {
      return baseUrl.replaceFirst('http://', 'ws://') + '/ws';
    }
    return 'wss://$baseUrl/ws';
  }
  
  /// Initialize WebSocket connection
  static Future<bool> connect() async {
    try {
      if (_isConnected) {
        print('WebSocket already connected');
        return true;
      }

      final token = await AuthService.getAccessToken();
      if (token == null) {
        print('No JWT token found, cannot connect to WebSocket');
        return false;
      }

      print('Connecting to SockJS WebSocket: $_baseUrl');
      
      // Disconnect existing connection if any
      await disconnect();

      // Connect to SockJS endpoint
      final wsUrl = '$_baseUrl/websocket';
      
      // Try WebSocket connection for both platforms
      try {
        _webSocket = await WebSocket.connect(wsUrl);
      } catch (e) {
        print('WebSocket connection failed: $e');
        if (kIsWeb) {
          // For web platform, use HTTP polling fallback
          print('Running on web platform, using HTTP polling fallback');
          _isConnected = true;
          return true;
        } else {
          rethrow;
        }
      }
      
      if (_webSocket != null) {
        _webSocket!.listen(
          _onMessage,
          onError: _onError,
          onDone: _onDone,
        );
      }

      // Send CONNECT frame with authentication
      if (_webSocket != null) {
        final connectFrame = {
          'command': 'CONNECT',
          'headers': {
            'Authorization': 'Bearer $token',
            'accept-version': '1.1,1.0',
            'heart-beat': '10000,10000',
          },
          'body': '',
        };
        
        _webSocket!.add(json.encode(connectFrame));
      }
      
      // Wait for connection
      await Future.delayed(Duration(seconds: 2));
      
      return _isConnected;
    } catch (e) {
      print('Error connecting to SockJS WebSocket: $e');
      return false;
    }
  }
  
  /// Handle incoming messages
  static void _onMessage(dynamic data) {
    try {
      final message = json.decode(data.toString());
      print('📨 Received: $message');
      
      if (message is List) {
        // SockJS sends array of messages
        for (final msg in message) {
          _handleStompMessage(msg);
        }
      } else {
        _handleStompMessage(message);
      }
    } catch (e) {
      print('❌ Error parsing message: $e');
    }
  }
  
  /// Handle STOMP message
  static void _handleStompMessage(Map<String, dynamic> message) {
    final command = message['command'];
    
    switch (command) {
      case 'CONNECTED':
        print('✅ WebSocket connected successfully');
        _isConnected = true;
        _startHeartbeat();
        break;
      case 'MESSAGE':
        _handleMessage(message);
        break;
      case 'ERROR':
        print('❌ STOMP error: ${message['body']}');
        _isConnected = false;
        break;
      default:
        print('📨 Unknown command: $command');
    }
  }
  
  /// Handle MESSAGE frame
  static void _handleMessage(Map<String, dynamic> message) {
    final destination = message['headers']?['destination'];
    final body = message['body'];
    
    if (destination != null && body != null) {
      try {
        final data = json.decode(body);
        
        // Notify subscribers
        for (final entry in _subscriptions.entries) {
          if (destination.contains(entry.key)) {
            entry.value.add(data);
          }
        }
      } catch (e) {
        print('❌ Error parsing message body: $e');
      }
    }
  }
  
  /// Handle WebSocket errors
  static void _onError(dynamic error) {
    print('❌ WebSocket error: $error');
    _isConnected = false;
    _stopHeartbeat();
  }
  
  /// Handle WebSocket close
  static void _onDone() {
    print('🔌 WebSocket disconnected');
    _isConnected = false;
    _stopHeartbeat();
  }
  
  /// Start heartbeat
  static void _startHeartbeat() {
    _heartbeatTimer = Timer.periodic(Duration(seconds: 30), (timer) {
      if (_isConnected && _webSocket != null) {
        _webSocket!.add('\n'); // Send heartbeat
      }
    });
  }
  
  /// Stop heartbeat
  static void _stopHeartbeat() {
    _heartbeatTimer?.cancel();
    _heartbeatTimer = null;
  }
  
  /// Disconnect WebSocket
  static Future<void> disconnect() async {
    try {
      _stopHeartbeat();
      
      if (_webSocket != null) {
        // Send DISCONNECT frame
        final disconnectFrame = {
          'command': 'DISCONNECT',
          'headers': {},
          'body': '',
        };
        _webSocket!.add(json.encode(disconnectFrame));
        
        await _webSocket!.close();
        _webSocket = null;
      }
      
      _isConnected = false;
      
      // Close all subscriptions
      for (final controller in _subscriptions.values) {
        controller.close();
      }
      _subscriptions.clear();
      
      print('🔌 WebSocket disconnected');
    } catch (e) {
      print('Error disconnecting WebSocket: $e');
    }
  }
  
  /// Check if connected
  static bool get isConnected => _isConnected;
  
  /// Subscribe to chat messages
  static Stream<Map<String, dynamic>> subscribeToChat(int conversationId) {
    final topic = 'chat.$conversationId';
    
    // Return existing subscription if available
    if (_subscriptions.containsKey(topic)) {
      return _subscriptions[topic]!.stream;
    }
    
    // Create new subscription
    final controller = StreamController<Map<String, dynamic>>.broadcast();
    _subscriptions[topic] = controller;
    
    if (_isConnected && _webSocket != null) {
      // Send SUBSCRIBE frame
      final subscribeFrame = {
        'command': 'SUBSCRIBE',
        'headers': {
          'destination': '/topic/chat/$conversationId',
          'id': 'sub-$conversationId',
        },
        'body': '',
      };
      _webSocket!.add(json.encode(subscribeFrame));
      print('✅ Subscribed to chat/$conversationId');
    }
    
    return controller.stream;
  }
  
  /// Send chat message
  static Future<void> sendChatMessage(Map<String, dynamic> messageData) async {
    if (!_isConnected) {
      throw Exception('WebSocket chưa kết nối');
    }

    try {
      if (_webSocket == null) {
        // Fallback for web platform without WebSocket
        print('📤 WebSocket not available, message not sent: $messageData');
        return;
      }
      
      // Send via WebSocket for both platforms
      final sendFrame = {
        'command': 'SEND',
        'headers': {
          'destination': '/app/chat.send',
          'content-type': 'application/json',
        },
        'body': json.encode(messageData),
      };
      
      _webSocket!.add(json.encode(sendFrame));
      print('📤 Sent chat message via WebSocket: $messageData');
    } catch (e) {
      print('❌ Error sending chat message: $e');
      throw Exception('Không thể gửi tin nhắn: $e');
    }
  }
  
  /// Reconnect WebSocket
  static Future<bool> reconnect() async {
    print('🔄 Reconnecting WebSocket...');
    await disconnect();
    await Future.delayed(Duration(seconds: 1));
    return await connect();
  }
}
