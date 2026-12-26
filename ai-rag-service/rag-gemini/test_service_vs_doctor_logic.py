#!/usr/bin/env python3
"""
Test script để kiểm tra logic gợi ý dịch vụ vs bác sĩ
"""

import requests
import json

BACKEND_URL = "http://localhost:8000"

def test_query(query, expected_type):
    """
    Test một query và kiểm tra kết quả
    
    Args:
        query: Câu hỏi test
        expected_type: "service" | "doctor" | "both" | "none"
    """
    print(f"\n{'='*80}")
    print(f"🧪 Test Query: {query}")
    print(f"   Expected: {expected_type}")
    print(f"{'='*80}")
    
    try:
        response = requests.post(
            f"{BACKEND_URL}/api/chat",
            json={
                "message": query,
                "conversation_history": [],
                "user_id": 1
            },
            timeout=30
        )
        
        if response.status_code == 200:
            data = response.json()
            
            num_doctors = len(data.get('recommended_doctors', []))
            num_services = len(data.get('recommended_services', []))
            
            print(f"\n📊 Results:")
            print(f"   👨‍⚕️ Doctors: {num_doctors}")
            print(f"   🏥 Services: {num_services}")
            
            # Validate result
            if expected_type == "service":
                if num_services > 0 and num_doctors == 0:
                    print(f"   ✅ PASS - Only services recommended (as expected)")
                    result = "PASS"
                else:
                    print(f"   ❌ FAIL - Expected only services, got doctors={num_doctors}, services={num_services}")
                    result = "FAIL"
                    
            elif expected_type == "doctor":
                if num_doctors > 0 and num_services == 0:
                    print(f"   ✅ PASS - Only doctors recommended (as expected)")
                    result = "PASS"
                else:
                    print(f"   ❌ FAIL - Expected only doctors, got doctors={num_doctors}, services={num_services}")
                    result = "FAIL"
                    
            elif expected_type == "both":
                if num_doctors > 0 and num_services > 0:
                    print(f"   ✅ PASS - Both recommended (as expected)")
                    result = "PASS"
                else:
                    print(f"   ❌ FAIL - Expected both, got doctors={num_doctors}, services={num_services}")
                    result = "FAIL"
                    
            elif expected_type == "none":
                if num_doctors == 0 and num_services == 0:
                    print(f"   ✅ PASS - Nothing recommended (as expected)")
                    result = "PASS"
                else:
                    print(f"   ❌ FAIL - Expected nothing, got doctors={num_doctors}, services={num_services}")
                    result = "FAIL"
            
            # Print details
            if num_services > 0:
                print(f"\n   🏥 Services recommended:")
                for svc in data['recommended_services']:
                    print(f"      - {svc['service_name']} ({svc['service_type']})")
            
            if num_doctors > 0:
                print(f"\n   👨‍⚕️ Doctors recommended:")
                for doc in data['recommended_doctors']:
                    print(f"      - {doc['doctor_name']} ({doc['specialty']})")
            
            return result
            
        else:
            print(f"   ❌ ERROR: HTTP {response.status_code}")
            print(f"   {response.text[:200]}")
            return "ERROR"
            
    except Exception as e:
        print(f"   ❌ EXCEPTION: {e}")
        return "ERROR"

def main():
    print("\n" + "="*80)
    print("🧪 TEST SUITE: Service vs Doctor Recommendation Logic")
    print("="*80)
    
    test_cases = [
        # Service-only queries
        ("Đặt gói khám tiền hôn nhân", "service"),
        ("Tôi muốn khám tổng quát", "service"),
        ("Có gói khám sức khỏe nào không?", "service"),
        ("Tôi cần xét nghiệm máu", "service"),
        ("Cho tôi xem dịch vụ chụp X-quang", "service"),
        ("Gói khám định kỳ có gì?", "service"),
        ("Khám sức khỏe doanh nghiệp", "service"),
        ("Khám tiền sản", "service"),
        
        # Doctor-only queries (symptoms)
        ("Tôi bị đau đầu và sốt cao", "doctor"),
        ("Con tôi 3 tuổi bị ho nhiều", "doctor"),
        ("Tôi muốn đặt lịch bác sĩ tim mạch", "doctor"),
        ("Cho tôi gặp bác sĩ nhi", "doctor"),
        ("Tôi bị đau bụng từ hôm qua", "doctor"),
        
        # Info queries (không gợi ý gì)
        ("Bệnh cúm là gì?", "none"),
        ("Triệu chứng của COVID-19", "none"),
        ("Làm sao để phòng ngừa bệnh?", "none"),
    ]
    
    results = {
        "PASS": 0,
        "FAIL": 0,
        "ERROR": 0
    }
    
    for query, expected in test_cases:
        result = test_query(query, expected)
        results[result] += 1
    
    # Summary
    print("\n" + "="*80)
    print("📊 TEST SUMMARY")
    print("="*80)
    total = sum(results.values())
    print(f"Total tests: {total}")
    print(f"✅ PASS: {results['PASS']} ({results['PASS']/total*100:.1f}%)")
    print(f"❌ FAIL: {results['FAIL']} ({results['FAIL']/total*100:.1f}%)")
    print(f"⚠️  ERROR: {results['ERROR']} ({results['ERROR']/total*100:.1f}%)")
    print("="*80)
    
    if results['FAIL'] == 0 and results['ERROR'] == 0:
        print("\n🎉 ALL TESTS PASSED!")
    else:
        print("\n⚠️  SOME TESTS FAILED - Review above for details")

if __name__ == "__main__":
    main()
