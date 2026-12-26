"""
Test script để kiểm tra chức năng đặt lịch dịch vụ
"""

import requests
import json

# URL của backend
BACKEND_URL = "http://localhost:8000"

def test_chat_with_service_request():
    """Test chat với yêu cầu về dịch vụ/gói khám"""
    
    test_queries = [
        "Tôi muốn khám tổng quát",
        "Có gói khám sức khỏe nào không?",
        "Tôi cần xét nghiệm máu",
        "Cho tôi xem các dịch vụ chụp X-quang",
        "Gói khám định kỳ có gì?"
    ]
    
    for query in test_queries:
        print(f"\n{'='*70}")
        print(f"🧪 Testing query: {query}")
        print(f"{'='*70}")
        
        response = requests.post(
            f"{BACKEND_URL}/api/chat",
            json={
                "message": query,
                "conversation_history": [],
                "user_id": 1  # Test user ID
            }
        )
        
        if response.status_code == 200:
            data = response.json()
            
            print(f"\n📝 Response: {data['response'][:200]}...")
            print(f"\n👨‍⚕️ Recommended Doctors: {len(data.get('recommended_doctors', []))}")
            print(f"🏥 Recommended Services: {len(data.get('recommended_services', []))}")
            
            # In chi tiết các dịch vụ được gợi ý
            if data.get('recommended_services'):
                print("\n🏥 SERVICE RECOMMENDATIONS:")
                for svc in data['recommended_services']:
                    print(f"\n  📋 {svc['service_name']}")
                    print(f"     Type: {svc['service_type']}")
                    print(f"     Price: {svc.get('price', 'N/A'):,} VNĐ" if svc.get('price') else "     Price: Liên hệ")
                    print(f"     Reason: {svc['reason']}")
                    print(f"     Service ID: {svc.get('service_id')}")
                    
                    # In thông tin về slots nếu có
                    if svc.get('available_slots'):
                        print(f"     ✅ Available slots: {len(svc['available_slots'])} days")
                        # In ra 2 ngày đầu tiên
                        for i, slot in enumerate(svc['available_slots'][:2]):
                            print(f"        - {slot['date']}: {slot['total_slots']} slots available")
                            print(f"          Times: {', '.join(slot['available_times'][:5])}...")
                    else:
                        print(f"     ⚠️  No available slots")
        else:
            print(f"❌ Error: {response.status_code}")
            print(response.text)

def test_get_service_slots():
    """Test trực tiếp API lấy slots của dịch vụ"""
    
    # Test với service ID = 22 (từ thông tin user cung cấp)
    service_id = 22
    date = "2025-11-21"
    
    print(f"\n{'='*70}")
    print(f"🧪 Testing direct service slots API")
    print(f"   Service ID: {service_id}")
    print(f"   Date: {date}")
    print(f"{'='*70}")
    
    # Gọi API backend Java
    response = requests.get(
        f"http://localhost:8080/api/appointments/invalid-services",
        params={
            "date": date,
            "serviceId": service_id
        }
    )
    
    if response.status_code == 200:
        data = response.json()
        print(f"\n✅ Response from Java backend:")
        print(json.dumps(data, indent=2, ensure_ascii=False))
        
        # Phân tích kết quả
        result = data.get("data", {})
        invalid_times = result.get("invalidTimes", [])
        
        print(f"\n📊 Analysis:")
        print(f"   Invalid times: {len(invalid_times)}")
        print(f"   Times: {invalid_times}")
        
        # Tính available times
        all_times = []
        # Morning shift
        for h in range(7, 12):
            all_times.extend([f"{h:02d}:00", f"{h:02d}:30"])
        # Afternoon shift  
        for h in range(12, 17):
            all_times.extend([f"{h:02d}:00", f"{h:02d}:30"])
        # Evening shift
        for h in range(17, 22):
            all_times.extend([f"{h:02d}:00", f"{h:02d}:30"])
        
        # Normalize invalid times (remove seconds)
        normalized_invalid = [t.split(":")[0] + ":" + t.split(":")[1] for t in invalid_times]
        
        available_times = [t for t in all_times if t not in normalized_invalid]
        
        print(f"\n   Total time slots: {len(all_times)}")
        print(f"   Available slots: {len(available_times)}")
        print(f"   First 10 available: {available_times[:10]}")
    else:
        print(f"❌ Error: {response.status_code}")
        print(response.text)

if __name__ == "__main__":
    print("\n" + "="*70)
    print("🧪 SERVICE BOOKING TEST SUITE")
    print("="*70)
    
    # Test 1: Chat với yêu cầu dịch vụ
    print("\n[TEST 1] Chat with service requests")
    try:
        test_chat_with_service_request()
    except Exception as e:
        print(f"❌ Test 1 failed: {e}")
    
    # Test 2: Lấy slots trực tiếp
    print("\n[TEST 2] Direct service slots API")
    try:
        test_get_service_slots()
    except Exception as e:
        print(f"❌ Test 2 failed: {e}")
    
    print("\n" + "="*70)
    print("✅ TEST SUITE COMPLETED")
    print("="*70)
